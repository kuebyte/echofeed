package com.echofeed.pool;

import com.echofeed.pool.config.PoolProperties;
import org.mybatis.spring.annotation.MapperScan;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

/**
 * EchoFeed 内容池服务启动入口。
 * <p>
 * 支持通过 Spring Profile（{@code all} / {@code api} / {@code event-consumer} / {@code report-consumer}）
 * 灵活控制单进程合跑或按职责拆分为三个独立进程运行。
 */
@SpringBootApplication
@MapperScan("com.echofeed.pool.mapper")
@EnableConfigurationProperties(PoolProperties.class)
public class CommunityPoolApplication {

    public static void main(String[] args) {
        SpringApplication.run(CommunityPoolApplication.class, args);
    }
}
