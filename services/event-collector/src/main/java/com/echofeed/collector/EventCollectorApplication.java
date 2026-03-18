package com.echofeed.collector;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;

/**
 * EchoFeed 前端埋点采集与分钟级频控服务启动入口（业务端口 :8086，管理端口 :9086）。
 */
@SpringBootApplication
@EnableFeignClients(basePackages = "com.echofeed.api.account")
public class EventCollectorApplication {

    public static void main(String[] args) {
        SpringApplication.run(EventCollectorApplication.class, args);
    }
}
