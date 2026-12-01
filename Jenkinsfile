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
                bat 'docker build -f producer/Dockerfile -t sma-producer .'
                bat 'docker build -f consumer/Dockerfile -t sma-consumer .'
            }
        }
    }
}
