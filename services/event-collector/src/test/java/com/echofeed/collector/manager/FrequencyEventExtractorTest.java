package com.echofeed.collector.manager;

import com.echofeed.collector.config.EventPayloadHttpMessageConverter;
import com.echofeed.collector.constant.FrequencyTimeWindow;
import com.echofeed.collector.dto.BatchEventReportDTO;
import com.echofeed.collector.dto.SingleEventReportDTO;
import com.echofeed.collector.enums.FrequencyDimension;
import io.github.kuebyte.base.security.context.UserContext;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 频控计数提取器与单次反序列化转换器单元测试（覆盖单条、批量包裹、游客防伪造、设备标识回退及跨分钟边界场景）。
 */
class FrequencyEventExtractorTest {

    private final EventPayloadHttpMessageConverter converter = new EventPayloadHttpMessageConverter(new ObjectMapper());
    private final FrequencyEventExtractor extractor = new FrequencyEventExtractor();

    private static final Instant FIXED_UTC = Instant.parse("2026-12-18T07:16:04Z");
    private static final String MINUTE = "202612181516";
    private static final String UID_KEY = "collector:freq:uid:" + MINUTE;
    private static final String DEVICE_KEY = "collector:freq:device:" + MINUTE;

    private static final UserContext AUTH_USER = UserContext.builder()
            .userId(100001L)
            .role("user")
            .authenticated(true)
            .build();
    private static final UserContext GUEST = UserContext.anonymous();

    @Test
    void shouldCountVerifiedUidAndIgnoreSpoofedBodyUid() {
        String payload = "{\"event\":\"community_post_exposure\",\"user_id\":\"999999\",\"device_id\":\"dev_abc123\",\"properties\":{\"uid\":\"888888\"}}";
        SingleEventReportDTO dto = converter.decodeSingle(payload.getBytes(StandardCharsets.UTF_8));
        List<FrequencyUpdate> updates = extractor.extractSingle(
                FIXED_UTC, dto.getPayload(), AUTH_USER, FrequencyTimeWindow::minuteKey);

        assertThat(updates).containsExactly(
                new FrequencyUpdate(FrequencyDimension.UID, MINUTE, UID_KEY, "100001", 1L),
                new FrequencyUpdate(FrequencyDimension.DEVICE_ID, MINUTE, DEVICE_KEY, "dev_abc123", 1L)
        );
    }

    @Test
    void shouldNeverCountUidForGuestEvenWhenBodySpoofsUserId() {
        String payload = "{\"event\":\"community_post_exposure\",\"user_id\":\"100001\",\"login_id\":\"100001\",\"properties\":{\"uid\":\"100001\",\"device_id\":\"550e8400-e29b-41d4-a716-446655440000\"}}";
        SingleEventReportDTO dto = converter.decodeSingle(payload.getBytes(StandardCharsets.UTF_8));
        List<FrequencyUpdate> updates = extractor.extractSingle(
                FIXED_UTC, dto.getPayload(), GUEST, FrequencyTimeWindow::minuteKey);

        assertThat(updates).containsExactly(
                new FrequencyUpdate(FrequencyDimension.DEVICE_ID, MINUTE, DEVICE_KEY, "550e8400-e29b-41d4-a716-446655440000", 1L)
        );
    }

    @Test
    void shouldFallbackToPropertiesDollarDeviceId() {
        String payload = "{\"event\":\"page_open\",\"device_id\":null,\"properties\":{\"device_id\":null,\"$device_id\":\"ab08\"}}";
        SingleEventReportDTO dto = converter.decodeSingle(payload.getBytes(StandardCharsets.UTF_8));
        List<FrequencyUpdate> updates = extractor.extractSingle(
                FIXED_UTC, dto.getPayload(), GUEST, FrequencyTimeWindow::minuteKey);

        assertThat(updates).containsExactly(
                new FrequencyUpdate(FrequencyDimension.DEVICE_ID, MINUTE, DEVICE_KEY, "ab08", 1L)
        );
    }

    @Test
    void shouldAggregateDeltasAcrossBatchArrayAndSkipNonObjectItems() {
        String payload = """
                [
                  {"event":"community_post_exposure","device_id":"dev_1"},
                  {"event":"community_post_exposure","device_id":"dev_1"},
                  {"event":"community_post_click","device_id":"dev_2"},
                  null,
                  "scalar"
                ]
                """;
        BatchEventReportDTO dto = converter.decodeBatch(payload.getBytes(StandardCharsets.UTF_8));
        assertThat(dto.isBatchFormatValid()).isTrue();

        List<FrequencyUpdate> updates = extractor.extractBatch(
                FIXED_UTC, dto.getEvents(), AUTH_USER, FrequencyTimeWindow::minuteKey);

        assertThat(updates).containsExactly(
                new FrequencyUpdate(FrequencyDimension.UID, MINUTE, UID_KEY, "100001", 3L),
                new FrequencyUpdate(FrequencyDimension.DEVICE_ID, MINUTE, DEVICE_KEY, "dev_1", 2L),
                new FrequencyUpdate(FrequencyDimension.DEVICE_ID, MINUTE, DEVICE_KEY, "dev_2", 1L)
        );
    }

    @Test
    void shouldSupportWrappedEventsAndDataObjectsAndRejectInvalidBatches() {
        BatchEventReportDTO eventsDto = converter.decodeBatch(
                "{\"events\":[{\"event\":\"e1\",\"device_id\":\"dev_wrap\"},{\"event\":\"e2\",\"device_id\":\"dev_wrap\"}]}"
                        .getBytes(StandardCharsets.UTF_8));
        assertThat(eventsDto.isBatchFormatValid()).isTrue();
        assertThat(extractor.extractBatch(FIXED_UTC, eventsDto.getEvents(), AUTH_USER, FrequencyTimeWindow::minuteKey))
                .containsExactly(
                        new FrequencyUpdate(FrequencyDimension.UID, MINUTE, UID_KEY, "100001", 2L),
                        new FrequencyUpdate(FrequencyDimension.DEVICE_ID, MINUTE, DEVICE_KEY, "dev_wrap", 2L)
                );

        BatchEventReportDTO dataDto = converter.decodeBatch(
                "{\"data\":[{\"event\":\"e1\",\"device_id\":\"dev_data\"}]}".getBytes(StandardCharsets.UTF_8));
        assertThat(dataDto.isBatchFormatValid()).isTrue();
        assertThat(extractor.extractBatch(FIXED_UTC, dataDto.getEvents(), GUEST, FrequencyTimeWindow::minuteKey))
                .containsExactly(
                        new FrequencyUpdate(FrequencyDimension.DEVICE_ID, MINUTE, DEVICE_KEY, "dev_data", 1L)
                );

        // 含空白的 device_id 忽略
        SingleEventReportDTO badDeviceDto = converter.decodeSingle(
                "{\"event\":\"page_open\",\"device_id\":\"bad device id\"}".getBytes(StandardCharsets.UTF_8));
        assertThat(extractor.extractSingle(FIXED_UTC, badDeviceDto.getPayload(), GUEST, FrequencyTimeWindow::minuteKey))
                .isEmpty();

        // 空数组与 null 批次均合法且零增量
        BatchEventReportDTO emptyArr = converter.decodeBatch("[]".getBytes(StandardCharsets.UTF_8));
        assertThat(emptyArr.isBatchFormatValid()).isTrue();
        assertThat(emptyArr.getEvents()).isEmpty();

        BatchEventReportDTO nullBatch = converter.decodeBatch("null".getBytes(StandardCharsets.UTF_8));
        assertThat(nullBatch.isBatchFormatValid()).isTrue();
        assertThat(nullBatch.getEvents()).isEmpty();

        // 批量对象缺失 events/data 字段 -> 标记格式非法以触发 @Valid 拒绝
        BatchEventReportDTO missingField = converter.decodeBatch("{\"event\":\"e1\"}".getBytes(StandardCharsets.UTF_8));
        assertThat(missingField.isBatchFormatValid()).isFalse();
    }

    @Test
    void shouldUseRequestArrivalBeijingMinuteAcrossBoundary() {
        SingleEventReportDTO dto = converter.decodeSingle(
                "{\"event\":\"community_post_exposure\",\"device_id\":\"dev_abc123\"}".getBytes(StandardCharsets.UTF_8));
        UserContext user = UserContext.builder()
                .userId(10008L)
                .role("user")
                .authenticated(true)
                .build();

        Instant t1 = Instant.parse("2026-12-18T07:16:59.999999999Z");
        Instant t2 = t1.plusNanos(1);

        List<FrequencyUpdate> first = extractor.extractSingle(t1, dto.getPayload(), user, FrequencyTimeWindow::minuteKey);
        List<FrequencyUpdate> second = extractor.extractSingle(t2, dto.getPayload(), user, FrequencyTimeWindow::minuteKey);

        assertThat(first).containsExactly(
                new FrequencyUpdate(FrequencyDimension.UID, "202612181516", "collector:freq:uid:202612181516", "10008", 1L),
                new FrequencyUpdate(FrequencyDimension.DEVICE_ID, "202612181516", "collector:freq:device:202612181516", "dev_abc123", 1L)
        );
        assertThat(second).containsExactly(
                new FrequencyUpdate(FrequencyDimension.UID, "202612181517", "collector:freq:uid:202612181517", "10008", 1L),
                new FrequencyUpdate(FrequencyDimension.DEVICE_ID, "202612181517", "collector:freq:device:202612181517", "dev_abc123", 1L)
        );
    }
}
