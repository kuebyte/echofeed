package com.echofeed.gateway;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * EchoFeed 内容社区 C 端聚合主网关启动入口。
 */
@SpringBootApplication
@EnableFeignClients(basePackages = "com.echofeed.api")
public class CommunityGatewayApplication {

    public static void main(String[] args) {
        SpringApplication.run(CommunityGatewayApplication.class, args);
    }
}
