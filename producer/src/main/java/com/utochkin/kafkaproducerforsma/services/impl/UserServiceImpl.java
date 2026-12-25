package com.utochkin.kafkaproducerforsma.services.impl;

import com.utochkin.kafkaproducerforsma.dto.response.UserResponse;
import com.utochkin.kafkaproducerforsma.events.FriendDeletedEvent;
import com.utochkin.kafkaproducerforsma.exceptions.BadInputDataException;
import com.utochkin.kafkaproducerforsma.exceptions.UserNotFoundException;
import com.utochkin.kafkaproducerforsma.mappers.UserMapper;
import com.utochkin.kafkaproducerforsma.models.User;
import com.utochkin.kafkaproducerforsma.repository.ChatRepository;
import com.utochkin.kafkaproducerforsma.repository.UserRepository;
import com.utochkin.kafkaproducerforsma.security.AdminAccessChecker;
import com.utochkin.kafkaproducerforsma.security.CurrentUserProvider;
import com.utochkin.kafkaproducerforsma.services.interfaces.UserService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Сервис пользователей: поиск, дружба, подписки.
 * Правила соцсети: заявка в друзья делает отправителя автоматически подписчиком,
 * принятие заявки делает пользователей друзьями (и взаимными подписчиками),
 * отписка от друга разрывает и дружбу — состояния «друзья без взаимной
 * подписки» не существует.
 */
@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class UserServiceImpl implements UserService {

    private final UserRepository userRepository;
    private final ChatRepository chatRepository;
    private final UserMapper userMapper;
    // Общая проверка прав администратора (одна на User/Chat/Post сервисы).
    private final AdminAccessChecker adminAccessChecker;
    // Текущий аутентифицированный пользователь (общий компонент сервисов).
    private final CurrentUserProvider currentUserProvider;
    // Публикация событий вместо прямого вызова ChatService развязывает цикл
    // UserService -> ChatService -> UserService: этот сервис ничего не знает
    // о ChatService, а за удаление чата отвечает FriendDeletedEventListener.
    private final ApplicationEventPublisher eventPublisher;

    // Ищет пользователя по имени; 404, если не найден.
    @Transactional(readOnly = true)
    @Override
    public User findByName(String username) {
        return userRepository.findByName(username).orElseThrow(UserNotFoundException::new);
    }

    // Возвращает пользователя по id; 404, если не найден.
    @Transactional(readOnly = true)
    @Override
    public User getById(Long userId) {
        return userRepository.findById(userId).orElseThrow(UserNotFoundException::new);
    }

    // Заявка в друзья: отправитель становится подписчиком и появляется
    // в списке заявок получателя. Повторная заявка другу или по уже
    // отправленной заявке — ошибка 400.
    @Override
    public Long sendFriendRequest(Long recipientId) {
        User requester = currentUserProvider.currentUser();
        checkNotSelfAction(requester, recipientId);

        // Обе строки блокируются SELECT FOR UPDATE: параллельное изменение
        // состояния той же пары (deleteFriend, unfollowUser, accept) не
        // вклинится между проверками «уже друг/заявка висит» и вставкой строк.
        User recipient = lockUserPair(requester, recipientId);
        if (requester.getFriends().contains(recipient)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s уже дружит с пользователем с id = %s", requester.getId(), recipientId));
        }
        if (recipient.getFriendRequests().contains(requester)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s уже отправил заявку в друзья пользователю с id = %s", requester.getId(), recipientId));
        }
        recipient.addFollower(requester);
        recipient.addFriendRequest(requester);
        log.info("Пользователь id={} отправил заявку в друзья пользователю id={}", requester.getId(), recipient.getId());
        return requester.getId();
    }


    // Принятие заявки: оба становятся друзьями и подписчиками друг на друга.
    // Если встречная заявка тоже существует (оба отправили друг другу) —
    // она удаляется: пользователи уже друзья, заявке негде висеть.
    @Override
    public Long acceptFriendRequest(Long requesterId) {
        User accepter = currentUserProvider.currentUser();
        checkNotSelfAction(accepter, requesterId);

        // Блокировка пары сериализует принятие с параллельным отклонением,
        // отпиской и удалением друга — иначе возможны потерянные обновления
        // таблиц friends/followers и «друзья без взаимной подписки».
        User requester = lockUserPair(accepter, requesterId);
        if (accepter.getFriends().contains(requester)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s уже дружит с пользователем с id = %s", accepter.getId(), requesterId));
        }
        removeExistingFriendRequest(accepter, requester);
        requester.deleteFriendRequest(accepter);
        accepter.addFriend(requester);
        requester.addFollower(accepter);
        log.info("Пользователь id={} принял заявку в друзья от пользователя id={}", accepter.getId(), requester.getId());
        return accepter.getId();
    }

    // Отклонение заявки: отправитель остаётся подписчиком (правило соцсети).
    @Override
    public Long rejectFriendRequest(Long requesterId) {
        User rejecter = currentUserProvider.currentUser();
        checkNotSelfAction(rejecter, requesterId);

        // Блокировка пары — по той же причине, что и в принятии заявки.
        User requester = lockUserPair(rejecter, requesterId);
        if (requester.getFriends().contains(rejecter)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s уже принял заявку пользователя с id = %s", rejecter.getId(), requesterId));
        }
        removeExistingFriendRequest(rejecter, requester);
        log.info("Пользователь id={} отклонил заявку в друзья от пользователя id={}", rejecter.getId(), requester.getId());
        return rejecter.getId();
    }

    // Отписка: удаляет текущего пользователя из подписчиков указанного.
    // Отписка от друга разрывает и дружбу: друзья — взаимные подписчики,
    // состояния «друзья без взаимной подписки» не существует. Каскад тот же,
    // что у deleteFriend: чат пары удаляется ПОСЛЕ коммита событием
    // FriendDeletedEvent. Вместе с подпиской отменяется и висящая заявка
    // в друзья: иначе получатель смог бы позже принять её и «восстановить»
    // дружбу, от которой отписавшийся уже отказался.
    @Override
    public Long unfollowUser(Long userId) {
        User unfollower = currentUserProvider.currentUser();
        checkNotSelfAction(unfollower, userId);

        User followed = lockUserPair(unfollower, userId);
        if (!followed.getFollowers().contains(unfollower)) {
            throw new BadInputDataException(String.format("Пользователь с id = %s не подписан на пользователя с id = %s", unfollower.getId(), userId));
        }
        // Отписка разрывает и дружбу: deleteFriend снимает дружбу в обе
        // стороны и подписку отписавшегося. Если дружбы не было — снимаем
        // только подписку.
        if (unfollower.getFriends().contains(followed)) {
            unfollower.deleteFriend(followed);
            chatRepository.findCommonChat(unfollower.getId(), followed.getId())
                    .ifPresent(chat -> eventPublisher.publishEvent(new FriendDeletedEvent(chat.getId())));
            log.info("Пользователь id={} отписался от пользователя id={}: дружба разорвана", unfollower.getId(), followed.getId());
        } else {
            followed.deleteFollower(unfollower);
            log.info("Пользователь id={} отписался от пользователя id={}", unfollower.getId(), followed.getId());
        }
        // Висящая заявка в друзья снимается при отписке в обоих случаях:
        // иначе получатель смог бы позже принять её и «восстановить»
        // дружбу, от которой отписавшийся уже отказался.
        followed.deleteFriendRequest(unfollower);
        return unfollower.getId();
    }

    // Удаление из друзей: инициатор отписывается, второй остаётся подписчиком.
    // Чат между бывшими друзьями удаляется ПОСЛЕ коммита этой транзакции —
    // слушателем FriendDeletedEventListener по событию FriendDeletedEvent.
    @Override
    public Long deleteFriend(Long friendId) {
        User initiator = currentUserProvider.currentUser();
        checkNotSelfAction(initiator, friendId);

        // Строки обоих блокируются SELECT FOR UPDATE (порядок тот же, что
        // у createChat — по возрастанию id): параллельные deleteFriend и
        // createChat сериализуются, и чат не останется между бывшими
        // друзьями.
        User friend = lockUserPair(initiator, friendId);
        if (!initiator.getFriends().contains(friend)) {
            throw new BadInputDataException(String.format("У пользователя с id = %s нет друга с id = %s", initiator.getId(), friendId));
        }
        initiator.deleteFriend(friend);
        log.info("Пользователь id={} удалил пользователя id={} из друзей и больше на него не подписан. Пользователь id={} все еще подписан на пользователя id={}", initiator.getId(), friend.getId(), friend.getId(), initiator.getId());

        // Чат пары (максимум один) ищется одним запросом вместо загрузки
        // всех чатов инициатора и друга. Поиск не смотрит на статус участия:
        // чат пары находится и после выхода одного из участников, поэтому
        // разрыв дружбы всегда убирает чат, а не оставляет его сиротой.
        chatRepository.findCommonChat(initiator.getId(), friend.getId())
                .ifPresent(chat -> eventPublisher.publishEvent(new FriendDeletedEvent(chat.getId())));
        return initiator.getId();
    }

    // Все пользователи: только для администратора, постранично.
    @Transactional(readOnly = true)
    @Override
    public List<UserResponse> getAllUsers(Pageable pageable) {
        adminAccessChecker.checkAdminAccess();
        return userMapper.toListResponse(userRepository.findAll(pageable).getContent());
    }

    // Ищет id пользователя по имени.
    @Transactional(readOnly = true)
    @Override
    public Long getUserIdByUsername(String username) {
        return findByName(username).getId();
    }

    // Список друзей текущего пользователя, постранично: страница и общее
    // число строк выбираются одним SQL-запросом, без полной загрузки
    // коллекции friends.
    @Transactional(readOnly = true)
    @Override
    public List<UserResponse> getFriendsOfCurrentUser(Pageable pageable) {
        return userMapper.toListResponse(userRepository.findFriendsByUserId(currentUserProvider.currentUser().getId(), pageable).getContent());
    }

    // Список подписчиков текущего пользователя, постранично — аналогично
    // друзьям.
    @Transactional(readOnly = true)
    @Override
    public List<UserResponse> getFollowersOfCurrentUser(Pageable pageable) {
        return userMapper.toListResponse(userRepository.findFollowersByUserId(currentUserProvider.currentUser().getId(), pageable).getContent());
    }

    // Блокирует строки обоих пользователей SELECT FOR UPDATE в порядке
    // возрастания id — тот же порядок, что у createChat и joinChat (единый
    // порядок обхода исключает взаимоблокировки), — и возвращает пользователя с
    // targetId. Все мутации состояния дружбы пары (заявка, принятие,
    // отклонение, deleteFriend, unfollowUser) сериализуются между собой и
    // с параллельным createChat той же пары.
    private User lockUserPair(User current, Long targetId) {
        Long minId = Math.min(current.getId(), targetId);
        Long maxId = Math.max(current.getId(), targetId);
        User first = userRepository.findByIdForUpdate(minId).orElseThrow(UserNotFoundException::new);
        User second = userRepository.findByIdForUpdate(maxId).orElseThrow(UserNotFoundException::new);
        return current.getId().equals(minId) ? second : first;
    }

    // Нельзя отправить заявку/принять её/отписаться/удалить из друзей
    // в отношении самого себя.
    private void checkNotSelfAction(User user, Long targetUserId) {
        if (user.getId().equals(targetUserId)) {
            throw new BadInputDataException("Нельзя выполнять это действие с самим собой");
        }
    }

    // Заявка должна существовать, иначе принимать/отклонять нечего:
    // удаляет её или бросает 400, если заявки не было.
    private void removeExistingFriendRequest(User recipient, User requester) {
        if (recipient.getFriendRequests().contains(requester)) {
            recipient.deleteFriendRequest(requester);
        } else
            throw new BadInputDataException(String.format("Нет заявки в друзья от пользователя %s", requester.getName()));
    }
}
