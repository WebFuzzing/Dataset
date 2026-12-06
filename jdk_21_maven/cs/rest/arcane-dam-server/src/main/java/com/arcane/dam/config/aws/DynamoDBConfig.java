package com.arcane.dam.config.aws;

// MODIFIED
//import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBMapper;
// MODIFIED
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
// MODIFIED
import software.amazon.awssdk.enhanced.dynamodb.DynamoDbEnhancedClient;
// MODIFIED

@Configuration
@RequiredArgsConstructor
public class DynamoDBConfig {

    private final AWSConfig awsConfig;

    // MODIFIED
    // AWS SDK v2 enhanced client instead of the v1 DynamoDBMapper. Was:
    //public DynamoDBMapper dynamoDBMapper() {
    //    return new DynamoDBMapper(awsConfig.buildAmazonDynamoDB());
    @Bean
    public DynamoDbEnhancedClient dynamoDbEnhancedClient() {
        return DynamoDbEnhancedClient.builder()
                .dynamoDbClient(awsConfig.buildAmazonDynamoDB())
                .build();
    }
    // MODIFIED
}
