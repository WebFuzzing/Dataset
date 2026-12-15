FROM amazoncorretto:21-alpine-jdk

COPY ./dist/menu-api-sut.jar .
COPY ./dist/jacocoagent.jar .




ENTRYPOINT \
    java \
    -javaagent:jacocoagent.jar=output=tcpserver,address=*,port=6300,append=false,dumponexit=false \
     -jar menu-api-sut.jar \
    --server.port=8080