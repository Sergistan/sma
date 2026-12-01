package com.utochlin.kafkaconsumerforsma.services.interfaces;

import com.utochkin.common.dto.PostDto;

public interface PostService {

    void notifySubscribersAboutPost(Long authorId, PostDto postDto);
}
