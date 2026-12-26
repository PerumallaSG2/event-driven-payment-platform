package com.gopi.payments.loan;

import com.gopi.payments.loan.service.LoansProperties;
import com.gopi.payments.loan.submission.MerchantProperties;
import com.gopi.payments.loan.submission.SubmissionProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
@EnableConfigurationProperties({LoansProperties.class, SubmissionProperties.class, MerchantProperties.class})
public class LoanServiceApplication {

    public static void main(String[] args) {
        SpringApplication.run(LoanServiceApplication.class, args);
    }
}
