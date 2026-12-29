package io.github.rezaandwenhao.orders;

import org.springframework.boot.SpringApplication;

public class TestDeliveryOrderServiceApplication {

    public static void main(String[] args) {
        SpringApplication.from(DeliveryOrderServiceApplication::main)
                .with(TestcontainersConfiguration.class)
                .run(args);
    }
}
