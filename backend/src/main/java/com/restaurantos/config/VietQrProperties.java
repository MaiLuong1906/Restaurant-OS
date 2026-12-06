package com.restaurantos.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Component
@ConfigurationProperties(prefix = "vietqr")
@Data
public class VietQrProperties {

    private String bankId = "MB";
    private String accountNo = "0000123456789";
    private String accountName = "PHO CO RESTAURANT DEMO";
}
