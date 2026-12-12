package career.jobs;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.*;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVRecord;
import org.apache.commons.csv.DuplicateHeaderMode;

final class JobImporter {
    static final int MAX_BYTES = 2 * 1024 * 1024;
    static final int MAX_ROWS = 1000;
    static final int JD_MAX = 8000;
    static final List<String> COLUMNS = List.of("external_id", "title", "company", "city", "employment_type", "hiring_track", "source_url", "responsibilities", "requirements", "expires_on");
    private static final Set<String> KINDS = Set.of("authorized", "simulated");
    private static final Set<String> TYPES = Set.of("intern", "full_time", "other", "unknown");
    private static final Set<String> TRACKS = Set.of("campus", "experienced", "other", "unknown");

    record Metadata(String kind, String sourceKey, LocalDate snapshotOn, String rightsNote, boolean rightsAccepted) {}
    record Row(String externalId, String title, String company, String city, String employmentType,
               String hiringTrack, String sourceUrl, String responsibilities, String requirements, LocalDate expiresOn) {}
    record DataRow(long number, Row row) {}

    static Metadata validate(Metadata meta, LocalDate today) {
        String kind = kind(meta.kind());
        String source = value(meta.sourceKey(), "来源标识", 80, true).toLowerCase(Locale.ROOT);
        if (!source.matches("[a-z0-9._-]+")) throw new IllegalArgumentException("来源标识仅允许英文字母、数字、点、下划线和短横线");
        String rights = value(meta.rightsNote(), "授权说明", 500, kind.equals("authorized"));
        if (kind.equals("authorized") && !meta.rightsAccepted()) throw new IllegalArgumentException("必须确认授权范围");
        if (meta.snapshotOn() == null || meta.snapshotOn().isAfter(today) || meta.snapshotOn().getYear() < 1900) {
            throw new IllegalArgumentException("快照日期无效或在未来");
        }
        return new Metadata(kind, source, meta.snapshotOn(), rights, meta.rightsAccepted());
    }

    static String kind(String kind) {
        if (kind == null || !KINDS.contains(kind)) throw new IllegalArgumentException("请指定授权或模拟岗位库");
        return kind;
    }

    static List<DataRow> read(byte[] bytes) {
        if (bytes.length > MAX_BYTES) throw new IllegalArgumentException("CSV 超过 2 MiB");
        final String contents;
        try { contents = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString(); }
        catch (CharacterCodingException ex) { throw new IllegalArgumentException("CSV 必须是有效 UTF-8"); }
        String text = contents.startsWith("\uFEFF") ? contents.substring(1) : contents;
        var parsed = new ArrayList<DataRow>();
        var ids = new HashSet<String>();
        try (var csv = CSVFormat.DEFAULT.builder().setHeader().setSkipHeaderRecord(true)
                .setDuplicateHeaderMode(DuplicateHeaderMode.DISALLOW).get().parse(new java.io.StringReader(text))) {
            if (csv.getHeaderNames().size() != COLUMNS.size() || !csv.getHeaderNames().containsAll(COLUMNS)) {
                throw new IllegalArgumentException("CSV 列名与模板不一致，请重新下载模板");
            }
            for (CSVRecord record : csv) {
                if (parsed.size() >= MAX_ROWS) throw new IllegalArgumentException("CSV 超过 1000 条记录");
                try {
                    if (!record.isConsistent()) throw new IllegalArgumentException("列数与模板不一致");
                    Row row = readRow(record);
                    if (!ids.add(row.externalId())) throw new IllegalArgumentException("外部 ID 重复");
                    parsed.add(new DataRow(record.getRecordNumber() + 1, row));
                } catch (IllegalArgumentException ex) {
                    throw new IllegalArgumentException("CSV 第 " + (record.getRecordNumber() + 1) + " 条记录（含表头）：" + ex.getMessage());
                }
            }
        } catch (IOException | UncheckedIOException ex) {
            throw new IllegalArgumentException("CSV 第 " + (parsed.size() + 2) + " 条记录附近（含表头）：引号或换行格式错误");
        }
        if (parsed.isEmpty()) throw new IllegalArgumentException("CSV 没有岗位记录");
        return List.copyOf(parsed);
    }

    private static Row readRow(CSVRecord r) {
        String url = value(r.get("source_url"), "原链接", 2048, false);
        if (!url.isEmpty()) {
            try {
                URI uri = URI.create(url);
                String scheme = uri.getScheme();
                if (!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme) || uri.getHost() == null || uri.getUserInfo() != null) throw new IllegalArgumentException();
            } catch (IllegalArgumentException ex) { throw new IllegalArgumentException("链接必须是合法的 HTTP(S) 地址"); }
        }
        String expiry = r.get("expires_on").strip();
        LocalDate expiresOn = null;
        if (!expiry.isEmpty()) {
            try {
                expiresOn = LocalDate.parse(expiry);
                if (expiresOn.getYear() < 1900 || expiresOn.getYear() > 9999) throw new IllegalArgumentException("有效期超出支持范围");
            } catch (DateTimeParseException ex) { throw new IllegalArgumentException("有效期必须使用 YYYY-MM-DD"); }
        }
        return new Row(value(r.get("external_id"), "外部 ID", 120, true),
            value(r.get("title"), "岗位名", 240, true), value(r.get("company"), "公司", 200, true),
            value(r.get("city"), "工作城市", 80, false), choice(r.get("employment_type"), TYPES, "岗位性质"),
            choice(r.get("hiring_track"), TRACKS, "招聘渠道"), url,
            value(r.get("responsibilities"), "职责", JD_MAX, false), value(r.get("requirements"), "任职要求", JD_MAX, false), expiresOn);
    }

    private static String choice(String input, Set<String> allowed, String label) {
        String normalized = input.strip().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) return "unknown";
        if (!allowed.contains(normalized)) throw new IllegalArgumentException(label + "不在模板选项中");
        return normalized;
    }

    static String value(String input, String label, int max, boolean required) {
        String result = input == null ? "" : input.strip();
        if (required && result.isEmpty()) throw new IllegalArgumentException(label + "不能为空");
        if (result.codePointCount(0, result.length()) > max || result.indexOf('\0') >= 0) throw new IllegalArgumentException(label + "长度或内容不合规");
        return result;
    }
}
