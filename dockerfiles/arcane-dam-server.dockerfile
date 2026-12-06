FROM amazoncorretto:21-alpine-jdk

COPY ./dist/arcane-dam-server-sut.jar .
COPY ./dist/jacocoagent.jar .




ENTRYPOINT \
    java \
    -javaagent:jacocoagent.jar=output=tcpserver,address=*,port=6300,append=false,dumponexit=false \
     -jar arcane-dam-server-sut.jar \
    --server.port=8080 --spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.security.oauth2.client.servlet.OAuth2ClientAutoConfiguration --aws.access_key=test --aws.secret_key=test --aws.region=us-east-1 --aws.endpoint=http://db:5000 --aws.s3.bucket-name=arcane-bucket --spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://db:5000/cognito-idp_us-east-1/.well-known/jwks.json --sample.jwe-key-value=classpath:certs/jwe.priv --spring.security.oauth2.client.registration.cognito.client-id=mg2ty7o5zinc42ei5e6ohtnanm --spring.security.oauth2.client.registration.cognito.client-secret=b3aa7efe-4458-4885-ab90-99a435a240ae --spring.security.oauth2.client.registration.cognito.scope=openid --spring.security.oauth2.client.provider.cognito.issuer-uri=http://db:5000