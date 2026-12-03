package com.wmssim.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

/** wms-sim 的 Spring Boot 薄壳；调度内核在 {@code kernel} 模块，不依赖这里。 */
@SpringBootApplication
public class WmsSimApplication {

    public static void main(String[] args) {
        SpringApplication.run(WmsSimApplication.class, args);
    }
}
