package com.echofeed.account.security;

import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 验证 BCrypt 密码编码器对标准 $2a$10$ 密文的签发与校验能力。
 */
class BcryptPasswordTest {

    // 对应初始化脚本 02_init_account.sql 中的 3 个演示种子账号密文（明文均为 DevOnly@2026）
    private static final String SEED_ADMIN_HASH = "$2a$10$4wQSfhOg0p3nT8cFT0VDQev0gJyBKinJlJPTtZ8dO/ZGR.vYot6Wi";
    private static final String SEED_CREATOR_HASH = "$2a$10$iW528jygqcPCAbPcxmC4/.pVNrzC8Nlk58UxXWdMrQFWbk8pX/cnq";
    private static final String SEED_USER_HASH = "$2a$10$PDwMRnMu8e7QMYYkvDLMguBxp5gxeMBshzPS0OjajhJw7Ienm3aIG";

    @Test
    void shouldVerifySeedBcryptHashesAndGenerate2aHashes() {
        BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(BCryptPasswordEncoder.BCryptVersion.$2A, 10);

        assertThat(encoder.matches("DevOnly@2026", SEED_ADMIN_HASH)).isTrue();
        assertThat(encoder.matches("DevOnly@2026", SEED_CREATOR_HASH)).isTrue();
        assertThat(encoder.matches("DevOnly@2026", SEED_USER_HASH)).isTrue();
        assertThat(encoder.matches("WrongPassword", SEED_ADMIN_HASH)).isFalse();

        String generated = encoder.encode("StrongPassword123");
        assertThat(generated).startsWith("$2a$10$");
        assertThat(encoder.matches("StrongPassword123", generated)).isTrue();
        assertThat(encoder.matches("WrongPassword", generated)).isFalse();
    }
}
