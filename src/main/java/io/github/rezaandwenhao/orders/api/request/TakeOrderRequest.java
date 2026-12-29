package io.github.rezaandwenhao.orders.api.request;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

public record TakeOrderRequest(
        @NotNull @Pattern(regexp = "TAKEN", message = "must be TAKEN") String status) {}
