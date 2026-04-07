package com.echofeed.post;

import org.apache.ibatis.annotations.Mapper;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * community-post 微服务启动入口（业务端口 :8082 / 管理端口 :9082）。
 */
@SpringBootApplication
@EnableScheduling
@EnableFeignClients(basePackages = "com.echofeed.api.account")
@MapperScan(basePackages = "com.echofeed.post", annotationClass = Mapper.class)
public class CommunityPostApplication {

    public static void main(String[] args) {
        SpringApplication.run(CommunityPostApplication.class, args);
    }
}
