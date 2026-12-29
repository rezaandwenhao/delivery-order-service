package io.github.rezaandwenhao.orders;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.webmvc.autoconfigure.error.ErrorMvcAutoConfiguration;

/** Without Spring's own error page, failures outside the controllers go to JsonErrorValve. */
@SpringBootApplication(exclude = ErrorMvcAutoConfiguration.class)
public class DeliveryOrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(DeliveryOrderServiceApplication.class, args);
    }
}
