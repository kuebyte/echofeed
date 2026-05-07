package com.echofeed.gateway.dto;

import com.echofeed.api.post.dto.comment.CreateCommentRequest;
import com.echofeed.gateway.converter.GatewayPostDtoConverter;
import com.echofeed.gateway.converter.GatewayPostDtoConverterImpl;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 评论与互动提醒强类型 DTO 严格 64 位 StringID 反序列化与未知扩展字段透传单元测试。
 */
class CommentStrictIdDeserializationTest {

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final GatewayPostDtoConverter converter = new GatewayPostDtoConverterImpl();

    @Test
    void deserializesCanonicalStringAndIntegerIdsAndPreservesExtraFields() throws Exception {
        String json = """
                {
                  "postId": "9007199254740993",
                  "parentId": "0",
                  "content": "hello",
                  "clientRequestId": "req-1",
                  "isAnonymous": true,
                  "futureExt": {"k": "v"}
                }
                """;
        CreateCommentReqDTO dto = objectMapper.readValue(json, CreateCommentReqDTO.class);
        assertThat(dto.getPostId()).isEqualTo(9007199254740993L);
        assertThat(dto.getParentId()).isEqualTo(0L);
        assertThat(dto.getAnonymous()).isTrue();
        assertThat(dto.getExtraFields()).containsKey("futureExt");

        // 通过 MapStruct 转换为 Feign DTO 后仍保留扩展字段与精确 64 位 ID 序列化
        CreateCommentRequest feignReq = converter.toCreateCommentRequest(dto);
        String serialized = objectMapper.writeValueAsString(feignReq);
        assertThat(serialized).contains("\"postId\":\"9007199254740993\"");
        assertThat(serialized).contains("\"futureExt\":{\"k\":\"v\"}");

        // 同样兼容纯整型数字 ID 入参
        CreateCommentReqDTO numericDto = objectMapper.readValue(
                "{\"postId\":9007199254740993,\"parentId\":42,\"content\":\"hi\"}",
                CreateCommentReqDTO.class
        );
        assertThat(numericDto.getPostId()).isEqualTo(9007199254740993L);
        assertThat(numericDto.getParentId()).isEqualTo(42L);
    }

    @Test
    void deserializesCanonicalIdArraysForSummaryAndReminders() throws Exception {
        CommentSummaryReqDTO summary = objectMapper.readValue(
                "{\"postIds\":[\"9007199254740993\", 1002]}",
                CommentSummaryReqDTO.class
        );
        assertThat(summary.getPostIds()).containsExactly(9007199254740993L, 1002L);

        MarkRemindersReadReqDTO readReq = objectMapper.readValue(
                "{\"reminderIds\":[\"3001\",\"3002\"]}",
                MarkRemindersReadReqDTO.class
        );
        assertThat(readReq.getReminderIds()).containsExactly(3001L, 3002L);
    }

    @Test
    void rejectsNonCanonicalIdStringsAndTypes() {
        // 拒绝前导零、正号、首尾空白、小数与非数字
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"postId\":\"0012\",\"content\":\"bad\"}", CreateCommentReqDTO.class))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"postId\":\"+1001\",\"content\":\"bad\"}", CreateCommentReqDTO.class))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"postId\":\" 42 \",\"content\":\"bad\"}", CreateCommentReqDTO.class))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"postId\":12.5,\"content\":\"bad\"}", CreateCommentReqDTO.class))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"postIds\":[\"1001\",\"012\"]}", CommentSummaryReqDTO.class))
                .isInstanceOf(Exception.class);
        assertThatThrownBy(() -> objectMapper.readValue(
                "{\"reminderIds\":[\"abc\"]}", MarkRemindersReadReqDTO.class))
                .isInstanceOf(Exception.class);
    }
}
