pipeline {
    agent any
    tools { jdk 'Java21' }
    environment {
        DOCKERHUB_NAMESPACE = 'sergistan'
        // Все образы проекта живут в одном репозитории Docker Hub,
        // сервисы различаются тегом: <сервис>-<номер сборки>
        DOCKERHUB_REPO = "${DOCKERHUB_NAMESPACE}/sma"
    }
    stages {
        stage('Checkout') {
            steps {
                checkout scm
            }
        }
        stage('Build & Test') {
            steps {
                powershell """
                  Write-Host "=== Собираем и тестируем producer и consumer ==="
                  .\\gradlew.bat clean :producer:build :consumer:build --no-daemon
                """
            }
        }
        stage('Build Docker Images') {
            steps {
                script {
                    // Контекст сборки — корень монорепо (образу нужен модуль common),
                    // сам Dockerfile лежит в модуле: -f producer/Dockerfile.
                    def services = ['producer', 'consumer']
                    services.each { svc ->
                        powershell """
                          Write-Host "=== Building Docker image for ${svc} ==="
                          docker build -f ${svc}/Dockerfile -t ${DOCKERHUB_REPO}:${svc}-${env.BUILD_NUMBER} .
                        """
                    }
                }
            }
        }
        stage('Push to Docker Hub') {
            steps {
                script {
                    // dockerhub-creds — существующий credential Jenkins
                    // (Username with password); withRegistry сам делает login/logout.
                    docker.withRegistry('', 'dockerhub-creds') {
                        def services = ['producer', 'consumer']
                        services.each { svc ->
                            powershell "docker push ${DOCKERHUB_REPO}:${svc}-${env.BUILD_NUMBER}"
                        }
                    }
                }
            }
        }
    }
    post {
        always {
            cleanWs()
        }
        success {
            echo '✅ Сборка и публикация образов успешно завершены'
        }
        failure {
            echo '❌ Что-то пошло не так, проверьте логи'
        }
    }
}
