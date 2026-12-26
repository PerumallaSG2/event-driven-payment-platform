package com.gopi.payments.loan.submission;

import org.springframework.boot.context.properties.ConfigurationProperties;

/** {@code loans.merchant.*}: how loan payments look to payment-api and fraud-detection. The place never changes. */
@ConfigurationProperties("loans.merchant")
public record MerchantProperties(String name, String category, String city, double latitude, double longitude) {
}
