#!/usr/bin/env bash

docker build -t arms:latest .
docker stack rm arms
sleep 25
# Keep the DB data, unless we need to reset, then uncomment
#docker volume rm arms_postgres_data arms_redis_data
#sleep 10
docker stack deploy -c docker-compose-swarm.yml arms

