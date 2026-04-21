package com.echofeed.post.comment.util;

import com.echofeed.post.comment.constant.CommentConstants;
import com.echofeed.post.comment.enums.CommentErrorCode;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.text.BreakIterator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * 评论核心纯规则工具：正文规范化、Unicode 字素簇计数、场景角色策略校验、
 * 幂等请求哈希（严格冻结外部历史落库契约）及文字头像截取。
 */
public final class CommentContentRules {

    private static final HexFormat HEX = HexFormat.of();
    private static final ObjectMapper CANONICAL_MAPPER = new ObjectMapper();

    private CommentContentRules() {
    }

    /**
     * 规范化评论正文并按 Unicode 字素簇校验长度：
     * 拒绝 NUL 字符、非法代理项、除换行与制表符外的控制字符以及仅含不可见/空白字符的正文。
     */
    public static String normalizeContent(String raw, int maxGraphemes) {
        if (raw == null || maxGraphemes <= 0) {
            throw CommentErrorCode.INVALID_CONTENT.toException();
        }
        if (containsUnpairedSurrogate(raw) || raw.indexOf('\0') >= 0) {
            throw CommentErrorCode.INVALID_CONTENT.toException();
        }
        String normalized = raw.replace("\r\n", "\n").replace("\r", "\n");
        normalized = trimUnicodeSpace(normalized);
        if (normalized.isEmpty()) {
            throw CommentErrorCode.INVALID_CONTENT.toException();
        }

        boolean visible = false;
        int len = normalized.length();
        for (int i = 0; i < len; ) {
            int cp = normalized.codePointAt(i);
            i += Character.charCount(cp);
            int type = Character.getType(cp);
            if ((type == Character.CONTROL || Character.isISOControl(cp)) && cp != '\n' && cp != '\t') {
                throw CommentErrorCode.INVALID_CONTENT.toException();
            }
            if (!isUnicodeSpace(cp)
                    && type != Character.FORMAT
                    && type != Character.NON_SPACING_MARK
                    && cp != 0x034F) {
                visible = true;
            }
        }
        if (!visible) {
            throw CommentErrorCode.INVALID_CONTENT.toException();
        }

        int graphemes = graphemeClusterCount(normalized);
        if (graphemes < 1 || graphemes > maxGraphemes) {
            throw CommentErrorCode.INVALID_CONTENT.toException();
        }
        return normalized;
    }

    /**
     * 按 Unicode 扩展字素簇统计完整字符数量。
     */
    public static int graphemeClusterCount(String s) {
        if (s == null || s.isEmpty()) {
            return 0;
        }
        BreakIterator it = BreakIterator.getCharacterInstance(Locale.ROOT);
        it.setText(s);
        int count = 0;
        int start = it.first();
        for (int end = it.next(); end != BreakIterator.DONE; start = end, end = it.next()) {
            if (end > start) {
                count++;
            }
        }
        return count;
    }

    /**
     * 校验场景与登录角色策略边界：discover 与 featured 均允许合法登录角色（roleLevel 为 1 或 2），未知场景返回 {@code invalid_scene}。
     */
    public static int resolveAudienceForScene(String scene, int roleLevel) {
        if (CommentConstants.SCENE_DISCOVER.equals(scene)) {
            if (roleLevel != CommentConstants.ROLE_LEVEL_USER
                    && roleLevel != CommentConstants.ROLE_LEVEL_CREATOR_OR_ADMIN) {
                throw CommentErrorCode.PERMISSION_DENIED.toException();
            }
            return 1;
        }
        if (CommentConstants.SCENE_FEATURED.equals(scene)) {
            if (roleLevel != CommentConstants.ROLE_LEVEL_USER
                    && roleLevel != CommentConstants.ROLE_LEVEL_CREATOR_OR_ADMIN) {
                throw CommentErrorCode.PERMISSION_DENIED.toException();
            }
            return 2;
        }
        throw CommentErrorCode.INVALID_SCENE.toException();
    }

    /**
     * 计算 V1 幂等请求哈希（主发现流实名评论默认协议）。
     * <p>
     * <b>【外部存量契约严格冻结 — 严禁修改键名、键顺序或转义规则！】</b>
     * 数据库 {@code tbl_community_comments.request_hash} 存量记录依赖固定 PascalCase JSON 键
     * {@code "PostID"}、{@code "ParentID"}、{@code "Content"} 以及 {@code < / > / &} 的
     * {@code \u003c / \u003e / \u0026} HTML 转义后的 SHA-256 十六进制摘要；修改任何字符都会导致线上重试触发幂等冲突。
     */
    public static String requestHashV1(long postId, long parentId, String normalizedContent) {
        Map<String, Object> payload = new LinkedHashMap<>(4);
        payload.put("PostID", postId);
        payload.put("ParentID", parentId);
        payload.put("Content", normalizedContent != null ? normalizedContent : "");
        return sha256Hex(toEscapedCanonicalJson(payload));
    }

    /**
     * 计算 V2 幂等请求哈希（纳入 {@code "IsAnonymous"} 选择）。
     * <p>
     * <b>【外部存量契约严格冻结 — 严禁修改键名、键顺序或转义规则！】</b>
     * 固定 PascalCase 键顺序：{@code "PostID" -> "ParentID" -> "Content" -> "IsAnonymous"}，
     * 并强制执行 {@code < / > / &} 到 {@code \u003c / \u003e / \u0026} 转义后再做 SHA-256。
     */
    public static String requestHashV2(long postId, long parentId, String normalizedContent, boolean isAnonymous) {
        Map<String, Object> payload = new LinkedHashMap<>(6);
        payload.put("PostID", postId);
        payload.put("ParentID", parentId);
        payload.put("Content", normalizedContent != null ? normalizedContent : "");
        payload.put("IsAnonymous", isAnonymous);
        return sha256Hex(toEscapedCanonicalJson(payload));
    }

    /**
     * 计算主发现流匿名感知幂等请求哈希（非匿名复用 V1，匿名追加 {@code IsAnonymous=true}）。
     */
    public static String anonymousRequestHash(long postId, long parentId, String normalizedContent, boolean isAnonymous) {
        if (!isAnonymous) {
            return requestHashV1(postId, parentId, normalizedContent);
        }
        return requestHashV2(postId, parentId, normalizedContent, true);
    }

    /**
     * 按场景返回当前协议哈希与历史兼容哈希（用于精选频道兼容 V1 落库哈希校验）。
     */
    public static RequestHashPair requestHashes(
            String scene,
            long postId,
            long parentId,
            String content,
            boolean isAnonymous
    ) {
        String legacy = requestHashV1(postId, parentId, content);
        if (CommentConstants.SCENE_FEATURED.equals(scene)) {
            return new RequestHashPair(requestHashV2(postId, parentId, content, isAnonymous), legacy);
        }
        return new RequestHashPair(anonymousRequestHash(postId, parentId, content, isAnonymous), "");
    }

    /**
     * 校验已落库评论的请求摘要是否与当前重试请求完全一致。
     */
    public static boolean requestHashMatches(
            String storedHash,
            boolean storedAnonymous,
            String currentHash,
            String legacyHash,
            boolean requestedAnonymous
    ) {
        if (currentHash != null && currentHash.equals(storedHash)) {
            return true;
        }
        return legacyHash != null
                && !legacyHash.isEmpty()
                && legacyHash.equals(storedHash)
                && storedAnonymous == requestedAnonymous;
    }

    /**
     * 截取用户名最后至多 2 个 Unicode 码点作为文字头像。
     */
    public static String avatarTextFromName(String name) {
        if (name == null || name.isEmpty()) {
            return "";
        }
        int[] cps = name.codePoints().toArray();
        if (cps.length <= 2) {
            return name;
        }
        return new String(cps, cps.length - 2, 2);
    }

    /**
     * 将对象按规范 JSON 规则序列化（固定键顺序并强制转义 {@code < -> \u003c}、{@code > -> \u003e}、{@code & -> \u0026}），
     * 严格保障存量幂等 SHA-256 摘要字节级一致。
     */
    static String toEscapedCanonicalJson(Object value) {
        String raw;
        try {
            raw = CANONICAL_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException ex) {
            throw new IllegalStateException("序列化评论幂等请求载荷失败", ex);
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            switch (ch) {
                case '<' -> sb.append("\\u003c");
                case '>' -> sb.append("\\u003e");
                case '&' -> sb.append("\\u0026");
                default -> sb.append(ch);
            }
        }
        return sb.toString();
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(input.getBytes(StandardCharsets.UTF_8));
            return HEX.formatHex(digest);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("JVM 缺少 SHA-256 实现", ex);
        }
    }

    private static boolean containsUnpairedSurrogate(String s) {
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (i + 1 >= len || !Character.isLowSurrogate(s.charAt(i + 1))) {
                    return true;
                }
                i++;
            } else if (Character.isLowSurrogate(c)) {
                return true;
            }
        }
        return false;
    }

    private static String trimUnicodeSpace(String s) {
        int start = 0;
        int end = s.length();
        while (start < end) {
            int cp = s.codePointAt(start);
            if (!isUnicodeSpace(cp)) {
                break;
            }
            start += Character.charCount(cp);
        }
        while (end > start) {
            int cp = s.codePointBefore(end);
            if (!isUnicodeSpace(cp)) {
                break;
            }
            end -= Character.charCount(cp);
        }
        return s.substring(start, end);
    }

    private static boolean isUnicodeSpace(int cp) {
        if (cp <= 0xFF) {
            return cp == '\t' || cp == '\n' || cp == 0x0B || cp == '\f' || cp == '\r'
                    || cp == ' ' || cp == 0x85 || cp == 0xA0;
        }
        int type = Character.getType(cp);
        return type == Character.SPACE_SEPARATOR
                || type == Character.LINE_SEPARATOR
                || type == Character.PARAGRAPH_SEPARATOR
                || Character.isWhitespace(cp);
    }

    /**
     * 幂等请求哈希对（当前协议哈希 + 历史兼容哈希）。
     */
    public record RequestHashPair(String current, String legacy) {
    }
}
