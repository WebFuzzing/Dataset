package org.menu.api;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/**
 * A restaurant menu API: categories, dishes and their pictures, with multipart uploads and
 * JSON Patch updates.
 */
@SpringBootApplication
public class MenuApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(MenuApiApplication.class, args);
    }
}
