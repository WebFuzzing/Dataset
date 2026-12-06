package em.external.com.arcane.dam;

import org.evomaster.client.java.controller.AuthUtils;
import org.evomaster.client.java.controller.ExternalSutController;
import org.evomaster.client.java.controller.InstrumentedSutStarter;
import org.evomaster.client.java.controller.api.dto.SutInfoDto;
import org.evomaster.client.java.controller.api.dto.auth.AuthenticationDto;
import org.evomaster.client.java.controller.problem.ProblemInfo;
import org.evomaster.client.java.controller.problem.RestProblem;
import org.evomaster.client.java.sql.DbSpecification;
import com.github.dockerjava.api.model.Ulimit;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.wait.strategy.Wait;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cognitoidentityprovider.CognitoIdentityProviderClient;
import software.amazon.awssdk.services.cognitoidentityprovider.model.AttributeType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.ExplicitAuthFlowsType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.MessageActionType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.UserPoolClientType;
import software.amazon.awssdk.services.cognitoidentityprovider.model.UserType;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.model.AttributeDefinition;
import software.amazon.awssdk.services.dynamodb.model.AttributeValue;
import software.amazon.awssdk.services.dynamodb.model.BillingMode;
import software.amazon.awssdk.services.dynamodb.model.KeySchemaElement;
import software.amazon.awssdk.services.dynamodb.model.KeyType;
import software.amazon.awssdk.services.dynamodb.model.ScalarAttributeType;
import software.amazon.awssdk.services.s3.S3Client;

import java.net.URI;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

public class ExternalEvoMasterController extends ExternalSutController {

    public static void main(String[] args) {

        int controllerPort = 40100;
        if (args.length > 0) {
            controllerPort = Integer.parseInt(args[0]);
        }
        int sutPort = 12345;
        if (args.length > 1) {
            sutPort = Integer.parseInt(args[1]);
        }
        String jarLocation = "cs/rest/arcane-dam-server/target";
        if (args.length > 2) {
            jarLocation = args[2];
        }
        if (!jarLocation.endsWith(".jar")) {
            jarLocation += "/arcane-dam-server-sut.jar";
        }

        int timeoutSeconds = 120;
        if (args.length > 3) {
            timeoutSeconds = Integer.parseInt(args[3]);
        }
        String command = "java";
        if (args.length > 4) {
            command = args[4];
        }

        ExternalEvoMasterController controller =
                new ExternalEvoMasterController(controllerPort, jarLocation, sutPort, timeoutSeconds, command);
        controller.setNeedsJdk17Options(true);

        InstrumentedSutStarter starter = new InstrumentedSutStarter(controller);

        starter.start();
    }

    // Cognito, S3 and DynamoDB in one container (LocalStack has no Cognito without a license)
    private static final String MOTO_IMAGE = "motoserver/moto:5.1.4";

    private static final int MOTO_PORT = 5000;

    private static final String AWS_REGION = "us-east-1";

    private static final String BUCKET = "arcane-bucket";

    // the table names and keys of the SUT's repositories
    private static final Map<String, String> TABLES = Map.of(
            "users", "id",
            "team", "id",
            "asset", "asset_id"
    );

    // id, email, password, first name
    private static final List<String[]> USERS = Arrays.asList(
            new String[]{"wfd-user-1", "wfd_user1@wfd.invalid", "Wfd-User-Pass1", "WfdUser1"},
            new String[]{"wfd-user-2", "wfd_user2@wfd.invalid", "Wfd-User-Pass2", "WfdUser2"}
    );

    private static final java.util.function.Consumer<com.github.dockerjava.api.command.CreateContainerCmd> modifier =
            cmd -> cmd.getHostConfig().withUlimits(new Ulimit[]{new Ulimit("nofile", 65536L, 65536L)});

    private static final GenericContainer moto = new GenericContainer(MOTO_IMAGE)
            .withCreateContainerCmdModifier(modifier)
            .withExposedPorts(MOTO_PORT)
            .waitingFor(Wait.forHttp("/moto-api/"))
            .withStartupTimeout(Duration.ofMinutes(3));

    private final int timeoutSeconds;
    private final int sutPort;
    private String jarLocation;

    private String awsEndpoint;
    private String userPoolId;
    private String clientId;
    private String clientSecret;

    private DynamoDbClient dynamo;
    private CognitoIdentityProviderClient cognito;

    public ExternalEvoMasterController() {
        this(40100, "../target/arcane-dam-server-sut.jar", 12345, 120, "java");
    }

    public ExternalEvoMasterController(String jarLocation) {
        this();
        this.jarLocation = jarLocation;
    }

    public ExternalEvoMasterController(int controllerPort, String jarLocation, int sutPort, int timeoutSeconds, String command) {
        this.sutPort = sutPort;
        this.jarLocation = jarLocation;
        this.timeoutSeconds = timeoutSeconds;
        setControllerPort(controllerPort);
        setJavaCommand(command);
    }

    @Override
    public String[] getInputParameters() {
        return new String[]{
                "--server.port=" + sutPort,
                // issuer-uri would trigger OIDC discovery at startup; the SUT does not use OAuth2 login
                "--spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.security.oauth2.client.servlet.OAuth2ClientAutoConfiguration",
                "--aws.access_key=test",
                "--aws.secret_key=test",
                "--aws.region=" + AWS_REGION,
                "--aws.endpoint=" + awsEndpoint,
                "--aws.s3.bucket-name=" + BUCKET,
                // moto picks the service from the first path segment, as the request is unsigned
                "--spring.security.oauth2.resourceserver.jwt.jwk-set-uri=" + awsEndpoint + "/cognito-idp_" + AWS_REGION + "/.well-known/jwks.json",
                "--sample.jwe-key-value=classpath:certs/jwe.priv",
                "--spring.security.oauth2.client.registration.cognito.client-id=" + clientId,
                "--spring.security.oauth2.client.registration.cognito.client-secret=" + clientSecret,
                "--spring.security.oauth2.client.registration.cognito.scope=openid",
                "--spring.security.oauth2.client.provider.cognito.issuer-uri=" + awsEndpoint + "/" + userPoolId
        };
    }

    @Override
    public String[] getJVMParameters() {
        return new String[]{};
    }

    @Override
    public String getBaseURL() {
        return "http://localhost:" + sutPort;
    }

    @Override
    public String getPathToExecutableJar() {
        return jarLocation;
    }

    @Override
    public String getLogMessageOfInitializedServer() {
        return "Started ArcaneDamServerApplication in";
    }

    @Override
    public long getMaxAwaitForInitializationInSeconds() {
        return timeoutSeconds;
    }

    @Override
    public void preStart() {
        moto.start();
        awsEndpoint = "http://" + moto.getHost() + ":" + moto.getMappedPort(MOTO_PORT);
        StaticCredentialsProvider credentials = StaticCredentialsProvider.create(AwsBasicCredentials.create("test", "test"));
        dynamo = DynamoDbClient.builder()
                .endpointOverride(URI.create(awsEndpoint))
                .region(Region.of(AWS_REGION))
                .credentialsProvider(credentials)
                .build();
        cognito = CognitoIdentityProviderClient.builder()
                .endpointOverride(URI.create(awsEndpoint))
                .region(Region.of(AWS_REGION))
                .credentialsProvider(credentials)
                .build();
        try (S3Client s3 = S3Client.builder()
                .endpointOverride(URI.create(awsEndpoint))
                .region(Region.of(AWS_REGION))
                .credentialsProvider(credentials)
                .forcePathStyle(true)
                .build()) {
            s3.createBucket(b -> b.bucket(BUCKET));
        }

        TABLES.forEach((table, key) -> dynamo.createTable(b -> b
                .tableName(table)
                .billingMode(BillingMode.PAY_PER_REQUEST)
                .attributeDefinitions(AttributeDefinition.builder().attributeName(key).attributeType(ScalarAttributeType.S).build())
                .keySchema(KeySchemaElement.builder().attributeName(key).keyType(KeyType.HASH).build())));

        // the SUT signs up and logs in with a client secret (CognitoService)
        userPoolId = cognito.createUserPool(b -> b.poolName("arcane")).userPool().id();
        UserPoolClientType client = cognito.createUserPoolClient(b -> b
                .userPoolId(userPoolId)
                .clientName("arcane")
                .generateSecret(true)
                .explicitAuthFlows(ExplicitAuthFlowsType.ALLOW_USER_PASSWORD_AUTH, ExplicitAuthFlowsType.ALLOW_REFRESH_TOKEN_AUTH))
                .userPoolClient();
        clientId = client.clientId();
        clientSecret = client.clientSecret();

        for (String[] user : USERS) {
            cognito.adminCreateUser(b -> b
                    .userPoolId(userPoolId)
                    .username(user[1])
                    .messageAction(MessageActionType.SUPPRESS)
                    .userAttributes(AttributeType.builder().name("email").value(user[1]).build()));
            cognito.adminSetUserPassword(b -> b.userPoolId(userPoolId).username(user[1]).password(user[2]).permanent(true));
        }
        seedUsersTable();
    }

    @Override
    public void postStart() {
    }

    @Override
    public void resetStateOfSUT() {
        TABLES.forEach(this::clearTable);
        seedUsersTable();

        // login needs both the Cognito user and its row in "users"; drop the ones the fuzzer registered
        Set<String> seeded = USERS.stream().map(u -> u[1]).collect(Collectors.toSet());
        cognito.listUsersPaginator(b -> b.userPoolId(userPoolId)).users().stream()
                .map(UserType::username)
                .filter(name -> !seeded.contains(name))
                .collect(Collectors.toList())
                .forEach(name -> cognito.adminDeleteUser(b -> b.userPoolId(userPoolId).username(name)));
    }

    @Override
    public void preStop() {
    }

    @Override
    public void postStop() {
        if (dynamo != null) {
            dynamo.close();
            dynamo = null;
        }
        if (cognito != null) {
            cognito.close();
            cognito = null;
        }
        moto.stop();
    }

    @Override
    public String getPackagePrefixesToCover() {
        return "com.arcane.dam.";
    }

    @Override
    public ProblemInfo getProblemInfo() {
        return new RestProblem(getBaseURL() + "/v3/api-docs", null);
    }

    @Override
    public SutInfoDto.OutputFormat getPreferredOutputFormat() {
        return SutInfoDto.OutputFormat.JAVA_JUNIT_5;
    }

    @Override
    public List<AuthenticationDto> getInfoForAuthentication() {
        return USERS.stream()
                .map(u -> AuthUtils.getForJsonTokenBearer(
                        u[3],
                        "/api/auth/login",
                        "{\"email\": \"" + u[1] + "\", \"password\": \"" + u[2] + "\"}",
                        "/token"))
                .collect(Collectors.toList());
    }

    @Override
    public List<DbSpecification> getDbSpecifications() {
        return null;
    }

    @Override
    public Object getDynamoDbConnection() {
        return dynamo;
    }

    private void seedUsersTable() {
        for (String[] user : USERS) {
            Map<String, AttributeValue> item = new HashMap<>();
            item.put("id", AttributeValue.fromS(user[0]));
            item.put("username", AttributeValue.fromS(user[1]));
            item.put("email", AttributeValue.fromS(user[1]));
            item.put("first_name", AttributeValue.fromS(user[3]));
            item.put("last_name", AttributeValue.fromS("Wfd"));
            item.put("role", AttributeValue.fromS("user"));
            item.put("is_enabled", AttributeValue.fromBool(true));
            dynamo.putItem(b -> b.tableName("users").item(item));
        }
    }

    // TODO replace with a reusable DynamoDB cleanup utility from client-java once it exists
    private void clearTable(String table, String key) {
        dynamo.scanPaginator(b -> b.tableName(table)).items().stream()
                .collect(Collectors.toList())
                .forEach(item -> dynamo.deleteItem(b -> b.tableName(table).key(Map.of(key, item.get(key)))));
    }
}
