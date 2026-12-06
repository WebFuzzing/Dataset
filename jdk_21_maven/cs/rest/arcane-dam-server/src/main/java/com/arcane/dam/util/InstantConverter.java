package com.arcane.dam.util;

// MODIFIED
// No longer a DynamoDBTypeConverter: AWS SDK v2 converts Instant itself
//import com.amazonaws.services.dynamodbv2.datamodeling.DynamoDBTypeConverter;
//
// MODIFIED
import java.time.Instant;

// MODIFIED
//public class InstantConverter implements DynamoDBTypeConverter<String, Instant> {
//    @Override
public class InstantConverter {
// MODIFIED
    public String convert(Instant instant) {
        return instant.toString();
    }

    // MODIFIED
    //@Override
    // MODIFIED
    public Instant unconvert(String value) {
        return Instant.parse(value);
    }
}
