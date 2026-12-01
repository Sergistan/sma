pipeline {
    agent any
    stages {
        stage('Build gradle') {
            steps {
                withGradle {
                    bat './gradlew clean :producer:build :consumer:build'
                }
            }
        }
        stage('Build docker images') {
            steps {
                bat 'docker build -f Dockerfile-producer -t sma-producer .'
                bat 'docker build -f Dockerfile-consumer -t sma-consumer .'
            }
        }
    }
}
