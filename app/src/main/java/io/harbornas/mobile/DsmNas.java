package io.harbornas.mobile;

import org.json.JSONArray;
import org.json.JSONObject;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.X509TrustManager;
import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.cert.CertificateException;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

final class DsmNas implements Nas {
    private static final String AUTH = "SYNO.API.Auth";
    private static final String INFO = "SYNO.API.Info";
    private static final String FILE = "SYNO.FileStation.";
    private static final String CONTAINER = "SYNO.Docker.Container";
    private static final String LOG = CONTAINER + ".Log";
    private static final String IMAGE = "SYNO.Docker.Image";
    private static final String PROJECT = "SYNO.Docker.Project";
    private static final String DEVICE = "SYNO.DSM.Info";
    private static final String SYSTEM = "SYNO.Core.System";
    private static final String UTILIZATION = "SYNO.Core.System.Utilization";
    private static final String NETWORK = "SYNO.DSM.Network";
    private static final String STORAGE = "SYNO.Storage.CGI.Storage";
    private static final int PAGE = 100;
    private static final long MAX_JSON = 16L * 1024 * 1024;
    private static final String DETAILS = "[\"size\",\"time\"]";
    private static final String QUERY = String.join(",", AUTH, DEVICE, SYSTEM, UTILIZATION, NETWORK, STORAGE, FILE + "List",
            FILE + "Search", FILE + "CreateFolder", FILE + "Rename", FILE + "Delete",
            FILE + "CopyMove", FILE + "Sharing", FILE + "Upload", FILE + "Download", CONTAINER, LOG, IMAGE, PROJECT);

    static final class CertificateApproval extends IOException {
        final X509Certificate certificate;
        final String fingerprint;

        CertificateApproval(X509Certificate certificate) throws Exception {
            super("DSM 证书需要手动确认");
            this.certificate = certificate;
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(certificate.getEncoded());
            StringBuilder formatted = new StringBuilder();
            for (byte value : digest) {
                if (formatted.length() > 0) formatted.append(':');
                formatted.append(String.format(Locale.ROOT, "%02X", value & 0xff));
            }
            fingerprint = formatted.toString();
        }
    }

    private static final class CertificateTrust implements X509TrustManager {
        private final X509Certificate approved;
        private volatile X509Certificate presented;

        CertificateTrust(X509Certificate approved) { this.approved = approved; }

        @Override public void checkServerTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            X509Certificate leaf = chain.length == 0 ? null : chain[0];
            if (approved == null) presented = leaf;
            if (approved == null || !approved.equals(leaf)) throw new CertificateException("Unapproved DSM certificate");
        }

        @Override public void checkClientTrusted(X509Certificate[] chain, String authType) throws CertificateException {
            throw new CertificateException("Client certificates are unsupported");
        }

        @Override public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }

        SSLSocketFactory socketFactory() throws Exception {
            SSLContext context = SSLContext.getInstance("TLS");
            context.init(null, new X509TrustManager[]{this}, null);
            return context.getSocketFactory();
        }
    }

    static final class DsmError extends IOException {
        final String api;
        final int code;

        DsmError(String api, int code) {
            super(description(api, code) + "（DSM " + code + "）");
            this.api = api;
            this.code = code;
        }

        boolean sessionExpired() { return !AUTH.equals(api) && (code == 106 || code == 107 || code == 119); }

        private static String description(String api, int code) {
            if (AUTH.equals(api)) {
                switch (code) {
                    case 400: return "账号或密码不正确";
                    case 401: return "此账号已停用";
                    case 402: return "此账号无 DSM 登录权限";
                    case 403: return "请输入两步验证动态码";
                    case 404: return "两步验证动态码有误或已过期";
                    case 406: return "请先在 DSM 完成两步验证设置";
                    case 407: return "来源 IP 受到 DSM 限制";
                    case 408: return "密码已过期，请在 DSM 更新";
                    default: break;
                }
            }
            switch (code) {
                case 101: return "DSM 无法处理这些请求参数";
                case 102: case 103: case 104: return "此 DSM 或套件版本不支持此操作";
                case 105: case 407: return "账号没有执行此操作的权限";
                case 106: case 107: case 119: return "连接会话已失效，请重新登录";
                case 408: return "文件或目录不存在";
                case 411: return "目标目录为只读";
                case 414: case 1003: case 1805: return "目标位置已有同名项目";
                case 415: return "账号存储配额不足";
                case 416: return "NAS 存储空间不足";
                default: return "DSM 返回操作错误";
            }
        }
    }

    private final URI base;
    private final X509Certificate approvedCertificate;
    private final SSLSocketFactory approvedSockets;
    private JSONObject endpoints;
    private String sid = "", token = "";

    static URI address(String input, boolean compatibility) throws Exception {
        String value = input.trim();
        if (!value.contains("://")) value = "https://" + value;
        final URI uri;
        try {
            uri = new URI(value);
        } catch (java.net.URISyntaxException ex) {
            throw new IOException("请输入有效的 DSM 地址");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!(scheme.equals("https") || scheme.equals("http")) || uri.getHost() == null
                || uri.getUserInfo() != null || uri.getQuery() != null || uri.getFragment() != null
                || (uri.getRawPath() != null && !uri.getRawPath().isEmpty() && !"/".equals(uri.getRawPath()))
                || uri.getPort() == 0 || uri.getPort() > 65535) {
            throw new IOException("请输入 DSM 根地址，例如 https://nas.example.com:5001");
        }
        if (scheme.equals("http") && !compatibility) throw new IOException("使用 HTTP 地址前，请开启兼容连接");
        return new URI(scheme, null, uri.getHost(), uri.getPort(), null, null, null);
    }

    static DsmNas signIn(URI base, String account, String password, String otp, boolean compatibility,
                         X509Certificate approvedCertificate) throws Exception {
        base = address(base.toString(), compatibility);
        boolean https = base.getScheme().equals("https");
        DsmNas nas = new DsmNas(base, compatibility && https ? approvedCertificate : null);
        try {
            nas.endpoints = data(nas.request("query.cgi", INFO, params("api", INFO, "version", "1",
                    "method", "query", "query", QUERY), true));
        } catch (SSLException failure) {
            if (compatibility && https && approvedCertificate == null) {
                X509Certificate certificate = presentedCertificate(base);
                if (certificate != null) throw new CertificateApproval(certificate);
            }
            throw failure;
        }
        if (!nas.has(AUTH)) throw new IOException("地址未提供群晖 DSM 登录接口");
        Map<String, String> form = params("account", account, "passwd", password,
                "session", "DSM", "format", "sid");
        int version = nas.version(AUTH, 3, 6);
        if (version >= 6) form.put("enable_syno_token", "yes");
        if (!otp.isEmpty()) form.put("otp_code", otp);
        JSONObject login = data(nas.call(AUTH, 3, 6, "login", form));
        nas.sid = login.getString("sid");
        nas.token = login.optString("synotoken", "");
        if (!nas.sid.matches("[A-Za-z0-9._~%+=/-]{1,1024}")) throw new IOException("DSM 返回了无效的会话标识");
        return nas;
    }

    private DsmNas(URI base, X509Certificate approvedCertificate) throws Exception {
        this.base = base;
        this.approvedCertificate = approvedCertificate;
        approvedSockets = approvedCertificate == null ? null : new CertificateTrust(approvedCertificate).socketFactory();
    }

    private static X509Certificate presentedCertificate(URI base) throws Exception {
        CertificateTrust trust = new CertificateTrust(null);
        HttpsURLConnection connection = (HttpsURLConnection) base.resolve("/webapi/query.cgi").toURL().openConnection();
        try {
            configure(connection);
            connection.setSSLSocketFactory(trust.socketFactory());
            connection.connect();
        } catch (SSLException rejected) {
            // This handshake records the certificate and rejects it before sending an HTTP request.
        } finally {
            connection.disconnect();
        }
        return trust.presented;
    }

    private boolean has(String api) { return endpoints.optJSONObject(api) != null; }

    private String endpoint(String api) throws IOException {
        JSONObject info = endpoints.optJSONObject(api);
        if (info == null) throw new IOException("此 NAS 未提供 " + api + " 接口");
        String path = info.optString("path");
        if (!path.matches("(?:[A-Za-z0-9_-]+/)*[A-Za-z0-9_.-]+\\.cgi")) {
            throw new IOException("DSM 返回了无效的接口路径");
        }
        return path;
    }

    private int version(String api, int min, int preferred) throws IOException {
        endpoint(api);
        JSONObject info = endpoints.optJSONObject(api);
        int available = Math.min(preferred, info.optInt("maxVersion", preferred));
        if (available < Math.max(min, info.optInt("minVersion", min))) {
            throw new IOException("此 NAS 的接口版本不兼容（" + api + "）");
        }
        return available;
    }

    private Map<String, String> fields(String api, int version, String method, Map<String, String> values) {
        Map<String, String> form = params("api", api, "version", String.valueOf(version), "method", method);
        form.putAll(values);
        if (!sid.isEmpty()) form.put("_sid", sid);
        if (!token.isEmpty()) form.put("SynoToken", token);
        return form;
    }

    private JSONObject call(String api, int min, int preferred, String method, Map<String, String> values) throws Exception {
        return request(endpoint(api), api, fields(api, version(api, min, preferred), method, values), false);
    }

    private JSONObject call(String api, int version, String method, String... values) throws Exception {
        return call(api, version, version, method, params(values));
    }

    private HttpURLConnection open(String path) throws IOException {
        HttpURLConnection connection = (HttpURLConnection) base.resolve(path).toURL().openConnection();
        configure(connection);
        if (approvedSockets != null) {
            HttpsURLConnection https = (HttpsURLConnection) connection;
            https.setSSLSocketFactory(approvedSockets);
            https.setHostnameVerifier((host, session) -> {
                try {
                    return approvedCertificate.equals(session.getPeerCertificates()[0]);
                } catch (javax.net.ssl.SSLPeerUnverifiedException ex) {
                    return false;
                }
            });
        }
        if (!sid.isEmpty()) connection.setRequestProperty("Cookie", "id=" + sid);
        if (!token.isEmpty()) connection.setRequestProperty("X-SYNO-TOKEN", token);
        return connection;
    }

    private static void configure(HttpURLConnection connection) {
        connection.setConnectTimeout(12000);
        connection.setReadTimeout(30000);
        connection.setInstanceFollowRedirects(false);
        connection.setUseCaches(false);
    }

    private JSONObject request(String path, String api, Map<String, String> form, boolean get) throws Exception {
        byte[] body = formEncode(form).getBytes(StandardCharsets.UTF_8);
        HttpURLConnection connection = open("/webapi/" + path + (get ? "?" + new String(body, StandardCharsets.UTF_8) : ""));
        try {
            connection.setRequestProperty("Accept", "application/json");
            if (!get) {
                connection.setRequestMethod("POST");
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                connection.setFixedLengthStreamingMode(body.length);
                try (OutputStream out = connection.getOutputStream()) { out.write(body); }
            }
            return response(connection, api);
        } finally {
            connection.disconnect();
        }
    }

    private static JSONObject response(HttpURLConnection connection, String api) throws Exception {
        int status = connection.getResponseCode();
        if (status < 200 || status >= 300) throw httpError(status);
        try (InputStream in = connection.getInputStream()) {
            return checked(new JSONObject(readText(in, MAX_JSON)), api);
        } catch (org.json.JSONException ex) {
            throw new IOException("服务器未返回有效的 DSM 响应");
        }
    }

    private static IOException httpError(int status) {
        if (status >= 300 && status < 400) return new IOException("服务器要求重定向，请填写最终的 DSM 地址");
        if (status == 401 || status == 403) return new IOException("服务器拒绝请求（HTTP " + status + "）");
        if (status == 413) return new IOException("上传超过服务器或反向代理允许的大小（HTTP 413）");
        return new IOException("服务器请求失败（HTTP " + status + "）");
    }

    private static JSONObject checked(JSONObject json, String api) throws IOException {
        if (!json.has("success")) throw new IOException("服务器未返回有效的 DSM 响应");
        if (!json.optBoolean("success")) {
            JSONObject error = json.optJSONObject("error");
            int code = error == null ? -1 : error.optInt("code", -1);
            JSONArray problems = error == null ? null : error.optJSONArray("errors");
            JSONObject first = problems == null ? null : problems.optJSONObject(0);
            if (first != null && (code == 400 || code == 401 || code == -1)) code = first.optInt("code", code);
            throw new DsmError(api, code);
        }
        return json;
    }

    private static JSONObject data(JSONObject json) {
        JSONObject value = json.optJSONObject("data");
        return value == null ? new JSONObject() : value;
    }

    @Override public Device device() throws Exception {
        JSONObject info = data(call(DEVICE, 1, 2, "getinfo", params()));
        JSONObject system = new JSONObject();
        if (has(SYSTEM)) {
            try { system = data(call(SYSTEM, 1, 3, "info", params())); }
            catch (DsmError ex) { if (ex.sessionExpired()) throw ex; }
            catch (IOException ignored) { }
        }
        String name = first(system.optString("hostname"), info.optString("hostname"),
                info.optString("server_name"), base.getHost());
        String model = first(system.optString("model"), info.optString("model"), info.optString("modelname"));
        String version = first(info.optString("version_string"), info.optString("version"),
                system.optString("firmware_ver"));
        String uptime = formatUptime(first(system.optString("up_time"), info.optString("up_time"), info.optString("uptime")));
        int temperature = system.optInt("sys_temp", -1);
        if (temperature < 0) temperature = info.optInt("temperature", -1);
        long ramMb = system.optLong("ram_size", -1);
        long memoryTotalBytes = ramMb > 0 ? ramMb * 1024L * 1024L : -1;
        return new Device(name, model, version, uptime, temperature, memoryTotalBytes);
    }

    @Override public Usage usage() throws Exception {
        if (!has(UTILIZATION)) return null;
        JSONObject result = data(call(UTILIZATION, 1, "get"));
        JSONObject cpu = result.optJSONObject("cpu");
        int percent = -1;
        if (cpu != null) {
            int user = cpu.optInt("user_load", -1);
            int system = cpu.optInt("system_load", -1);
            int other = cpu.optInt("other_load", -1);
            if (user >= 0 && user <= 100 && system >= 0 && system <= 100 && other >= 0 && other <= 100) {
                percent = Math.min(100, user + system + other);
            }
        }
        long receive = -1;
        long send = -1;
        JSONArray network = result.optJSONArray("network");
        for (int index = 0; network != null && index < network.length(); index++) {
            JSONObject link = network.optJSONObject(index);
            if (link != null && "total".equals(link.optString("device"))) {
                receive = link.optLong("rx", -1);
                send = link.optLong("tx", -1);
                break;
            }
        }
        int memPercent = -1;
        long memUsedBytes = -1;
        long memTotalBytes = -1;
        JSONObject memory = result.optJSONObject("memory");
        if (memory != null) {
            int realUsage = memory.optInt("real_usage", -1);
            long totalReal = memory.optLong("total_real", -1);
            long availReal = memory.optLong("avail_real", -1);
            long memorySize = memory.optLong("memory_size", -1);
            if (totalReal > 0) memTotalBytes = totalReal * 1024L;
            else if (memorySize > 0) memTotalBytes = memorySize * 1024L;
            if (realUsage >= 0 && realUsage <= 100) memPercent = realUsage;
            else if (totalReal > 0 && availReal >= 0 && availReal <= totalReal) {
                memPercent = (int) Math.min(100, Math.round(100.0 * (totalReal - availReal) / totalReal));
            }
            if (totalReal > 0 && availReal >= 0 && availReal <= totalReal) {
                long cached = Math.max(0, memory.optLong("cached", 0));
                long buffer = Math.max(0, memory.optLong("buffer", 0));
                long active = totalReal - availReal - cached - buffer;
                memUsedBytes = (active >= 0 ? active : totalReal - availReal) * 1024L;
            } else if (memTotalBytes > 0 && memPercent >= 0) {
                memUsedBytes = Math.round(memTotalBytes * (memPercent / 100.0));
            }
        }
        return new Usage(percent, receive, send, memPercent, memUsedBytes, memTotalBytes);
    }

    @Override public List<NetworkInterface> networkInterfaces() throws Exception {
        if (!has(NETWORK)) throw new IOException("此 DSM 未提供网口地址");
        JSONArray links = data(call(NETWORK, 2, "list")).optJSONArray("interfaces");
        if (links == null) throw new IOException("DSM 未返回网口信息");
        List<NetworkInterface> interfaces = new ArrayList<>();
        for (int index = 0; index < links.length(); index++) {
            JSONObject link = links.optJSONObject(index);
            if (link == null) continue;
            List<String> addresses = new ArrayList<>();
            JSONArray ipv4 = link.optJSONArray("ip");
            addAddresses(addresses, ipv4);
            addAddresses(addresses, link.optJSONArray("ipv6"));
            if (!addresses.isEmpty()) {
                interfaces.add(new NetworkInterface(link.optString("id", ""), addresses, networkDetails(link, ipv4)));
            }
        }
        return interfaces;
    }

    @Override public StorageSummary storage() throws Exception {
        if (!has(STORAGE)) return null;
        JSONObject result = data(call(STORAGE, 1, "load_info"));
        List<StorageVolume> volumes = new ArrayList<>();
        JSONArray volumeItems = firstArray(result, "volumes", "vol_info");
        if (volumeItems != null) {
            for (int index = 0; index < volumeItems.length(); index++) {
                JSONObject item = volumeItems.optJSONObject(index);
                if (item == null) continue;
                String name = first(item.optString("display_name"), item.optString("id"), item.optString("vol_path"), "存储卷");
                String rawStatus = first(item.optString("status"), "normal");
                String fs = first(item.optString("fs_type"), item.optString("fs"));
                JSONObject size = item.optJSONObject("size");
                long total = parseLong(size == null ? item.opt("total_size") : size.opt("total"), -1);
                long used = parseLong(size == null ? item.opt("used_size") : size.opt("used"), -1);
                long free = total > 0 && used >= 0 && used <= total ? total - used : -1;
                boolean healthy = "normal".equalsIgnoreCase(rawStatus) || "healthy".equalsIgnoreCase(rawStatus);
                volumes.add(new StorageVolume(name, storageStatus(rawStatus), fs, total, free, healthy));
            }
        }
        List<DiskInfo> disks = new ArrayList<>();
        JSONArray diskItems = firstArray(result, "disks", "disk_info");
        if (diskItems != null) {
            for (int index = 0; index < diskItems.length(); index++) {
                JSONObject item = diskItems.optJSONObject(index);
                if (item == null) continue;
                String name = first(item.optString("name"), item.optString("longName"), item.optString("id"), "硬盘");
                String model = first(item.optString("model"), item.optString("vendor")).trim();
                String rawStatus = first(item.optString("status"), item.optString("smart_status"));
                int temp = item.optInt("temp", -1);
                boolean healthy = rawStatus.isEmpty() || "normal".equalsIgnoreCase(rawStatus)
                        || "healthy".equalsIgnoreCase(rawStatus);
                disks.add(new DiskInfo(name, model, storageStatus(rawStatus), temp, healthy));
            }
        }
        return new StorageSummary(volumes, disks);
    }

    @Override public boolean powerControlAvailable() { return has(SYSTEM); }

    @Override public void powerControl(boolean reboot) throws Exception {
        if (!has(SYSTEM)) throw new IOException("此 DSM 未提供电源控制接口");
        call(SYSTEM, 1, 1, reboot ? "reboot" : "shutdown", params());
    }

    private static String networkDetails(JSONObject link, JSONArray ipv4) {
        List<String> parts = new ArrayList<>();
        String status = first(link.optString("status"), link.optBoolean("up", false) ? "connected" : "");
        if ("connected".equalsIgnoreCase(status) || "up".equalsIgnoreCase(status)) parts.add("已连接");
        else if ("disconnected".equalsIgnoreCase(status) || "down".equalsIgnoreCase(status)) parts.add("未连接");
        else if (!status.isEmpty()) parts.add(status);
        int speed = link.optInt("speed", -1);
        if (speed > 0) parts.add(speed >= 1000 && speed % 1000 == 0 ? (speed / 1000) + " Gbps" : speed + " Mbps");
        String mask = firstField(ipv4, "mask");
        if (!mask.isEmpty()) parts.add("子网 " + mask);
        String gateway = first(link.optString("gateway"), firstField(ipv4, "gateway"));
        if (!gateway.isEmpty()) parts.add("网关 " + gateway);
        return String.join(" · ", parts);
    }

    private static String firstField(JSONArray records, String key) {
        for (int index = 0; records != null && index < records.length(); index++) {
            JSONObject record = records.optJSONObject(index);
            String value = record == null ? "" : record.optString(key).trim();
            if (!value.isEmpty() && !value.equals("0.0.0.0")) return value;
        }
        return "";
    }

    private static String storageStatus(String raw) {
        if (raw == null || raw.isEmpty()) return "状态未知";
        switch (raw.toLowerCase(Locale.ROOT)) {
            case "normal":
            case "healthy":
                return "正常";
            case "background":
            case "checking":
                return "检查中";
            case "degraded":
                return "降级";
            case "crashed":
                return "已损毁";
            case "attention":
            case "warning":
                return "需要注意";
            default:
                return raw;
        }
    }

    private static String formatUptime(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "";
        String value = raw.trim();
        if (value.matches("[0-9]+")) {
            long seconds = Long.parseLong(value);
            long days = seconds / 86400;
            long hours = (seconds % 86400) / 3600;
            long minutes = (seconds % 3600) / 60;
            if (days > 0) return days + "天 " + hours + "小时";
            if (hours > 0) return hours + "小时 " + minutes + "分";
            return Math.max(1, minutes) + "分钟";
        }
        return value.replace("days", "天").replace("day", "天");
    }

    private static long parseLong(Object value, long fallback) {
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof String) {
            try { return Long.parseLong(((String) value).trim()); }
            catch (NumberFormatException ignored) { }
        }
        return fallback;
    }

    private static void addAddresses(List<String> addresses, JSONArray records) {
        for (int index = 0; records != null && index < records.length(); index++) {
            JSONObject record = records.optJSONObject(index);
            Object value = record == null ? null : record.opt("address");
            if (!(value instanceof String)) continue;
            String address = ((String) value).trim();
            if (address.isEmpty() || address.equals("0.0.0.0") || address.equals("::")) continue;
            if (!addresses.contains(address)) addresses.add(address);
        }
    }

    @Override public Page files(String folder, int offset, String sort, boolean descending) throws Exception {
        boolean root = folder.isEmpty();
        Map<String, String> values = params("offset", String.valueOf(offset), "limit", String.valueOf(PAGE),
                "additional", root ? "[\"volume_status\"]" : DETAILS, "sort_by", sort,
                "sort_direction", descending ? "desc" : "asc");
        if (!root) values.put("folder_path", quote(folder));
        JSONObject result = data(call(FILE + "List", 2, 2, root ? "list_share" : "list", values));
        return page(result, root ? "shares" : "files", offset, PAGE);
    }

    private static Page page(JSONObject result, String key, int offset, int limit) throws IOException {
        JSONArray items = result.optJSONArray(key);
        if (items == null) throw new IOException("DSM 返回的文件列表格式无法识别");
        List<Entry> entries = new ArrayList<>();
        for (int index = 0; index < items.length(); index++) {
            JSONObject item = items.optJSONObject(index);
            if (item == null) throw new IOException("DSM 返回了无法识别的文件项目");
            JSONObject additional = item.optJSONObject("additional");
            JSONObject time = additional == null ? null : additional.optJSONObject("time");
            JSONObject volume = additional == null ? null : additional.optJSONObject("volume_status");
            String path = item.optString("path");
            String name = item.optString("name");
            if (!path.startsWith("/") || name.isEmpty()) throw new IOException("DSM 返回了无效的文件路径");
            entries.add(new Entry(path, name, item.optBoolean("isdir", "shares".equals(key)),
                    additional == null ? -1 : additional.optLong("size", -1),
                    time == null ? 0 : time.optLong("mtime", 0),
                    volume == null ? 0 : volume.optLong("totalspace"),
                volume == null ? -1 : volume.optLong("freespace", -1)));
        }
        int total = result.optInt("total", -1);
        return new Page(entries, items.length() > 0 && (total < 0 ? items.length() >= limit : offset + items.length() < total));
    }

    @Override public Page search(String folder, String pattern) throws Exception {
        final String api = FILE + "Search";
        JSONArray folders = new JSONArray();
        if (folder.isEmpty()) {
            int offset = 0;
            Page batch;
            do {
                batch = files("", offset, "name", false);
                for (Entry entry : batch.entries) folders.put(entry.path);
                offset += batch.entries.size();
            } while (batch.more);
            if (folders.length() == 0) return new Page(new ArrayList<>(), false);
        } else {
            folders.put(folder);
        }
        JSONObject task = data(call(api, 2, "start", "folder_path", folders.toString(),
                "pattern", quote(pattern), "recursive", "true"));
        String id = task.getString("taskid");
        boolean finished = false;
        try {
            for (int attempt = 0; attempt < 45; attempt++) {
                JSONObject result = data(call(api, 2, "list", "taskid", quote(id),
                        "offset", "0", "limit", "200", "additional", DETAILS));
                if (result.optBoolean("finished")) {
                    finished = true;
                    return page(result, "files", 0, 200);
                }
                Thread.sleep(600);
            }
            throw new IOException("NAS 搜索超时，请缩小搜索目录后重试");
        } finally {
            if (!finished) quietCall(api, "stop", id);
            quietCall(api, "clean", id);
        }
    }

    private void quietCall(String api, String method, String id) {
        try { call(api, 1, 2, method, params("taskid", quote(id))); }
        catch (Exception ignored) { }
    }

    @Override public void mkdir(String folder, String name) throws Exception {
        validName(name);
        call(FILE + "CreateFolder", 2, "create", "folder_path", array(folder), "name", array(name),
                "force_parent", "false");
    }

    @Override public void rename(Entry entry, String name) throws Exception {
        validName(name);
        call(FILE + "Rename", 2, "rename", "path", array(entry.path), "name", array(name));
    }

    @Override public void delete(Entry entry) throws Exception {
        background(FILE + "Delete", 2, params("path", array(entry.path), "recursive", "true"));
    }

    @Override public void copyMove(Entry entry, String destination, boolean move) throws Exception {
        if (destination.isEmpty() || destination.equals(entry.path) || destination.startsWith(entry.path + "/")) {
            throw new IOException("请选择其他目标目录");
        }
        background(FILE + "CopyMove", 3, params("path", array(entry.path), "dest_folder_path",
                quote(destination), "remove_src", String.valueOf(move)));
    }

    private void background(String api, int version, Map<String, String> params) throws Exception {
        String id = data(call(api, version, version, "start", params)).getString("taskid");
        long until = System.nanoTime() + 60_000_000_000L;
        try {
            while (System.nanoTime() < until) {
                JSONObject status = data(call(api, version, "status", "taskid", quote(id)));
                JSONArray errors = status.optJSONArray("errors");
                JSONObject problem = errors == null ? null : errors.optJSONObject(0);
                if (problem != null) throw new DsmError(api, problem.optInt("code", -1));
                if (status.optBoolean("finished")) return;
                Thread.sleep(650);
            }
        } catch (DsmError ex) {
            throw ex;
        } catch (IOException ex) {
            throw new IOException("暂时无法确认结果，任务可能仍在 NAS 上运行，请在 DSM 中查看任务状态");
        }
        throw new IOException("NAS 仍在处理任务，请稍后刷新或在 File Station 查看任务状态");
    }

    @Override public String share(Entry entry, String password, String expiry) throws Exception {
        Map<String, String> params = params("path", array(entry.path));
        if (!password.isEmpty()) params.put("password", quote(password));
        if (!expiry.isEmpty()) params.put("date_expired", quote(expiry));
        JSONArray links = data(call(FILE + "Sharing", 3, 3, "create", params)).optJSONArray("links");
        JSONObject link = links == null ? null : links.optJSONObject(0);
        if (link == null) throw new IOException("DSM 未返回分享链接");
        if (link.optInt("error") != 0) throw new DsmError(FILE + "Sharing", link.optInt("error"));
        String url = link.optString("url");
        URI parsed = URI.create(url);
        if (parsed.getHost() == null || !("http".equals(parsed.getScheme()) || "https".equals(parsed.getScheme()))) {
            throw new IOException("DSM 返回了无效的分享链接");
        }
        return url;
    }

    @Override public void upload(String folder, String name, InputStream input, long size, Progress progress) throws Exception {
        validName(name);
        String api = FILE + "Upload";
        Map<String, String> values = fields(api, version(api, 2, 3), "upload",
                params("path", folder, "create_parents", "false"));
        String boundary = "Harbor" + UUID.randomUUID().toString().replace("-", "");
        StringBuilder start = new StringBuilder();
        for (Map.Entry<String, String> part : values.entrySet()) {
            start.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"")
                    .append(part.getKey()).append("\"\r\n\r\n").append(part.getValue()).append("\r\n");
        }
        if (name.indexOf('"') >= 0) throw new IOException("请先移除上传文件名中的英文双引号");
        start.append("--").append(boundary).append("\r\nContent-Disposition: form-data; name=\"file\"; filename=\"")
                .append(name).append("\"\r\nContent-Type: application/octet-stream\r\n\r\n");
        byte[] first = start.toString().getBytes(StandardCharsets.UTF_8);
        byte[] last = ("\r\n--" + boundary + "--\r\n").getBytes(StandardCharsets.US_ASCII);
        if (size < 0 || size > Long.MAX_VALUE - first.length - last.length) throw new IOException("无法确定上传文件的大小");
        HttpURLConnection connection = open("/webapi/" + endpoint(api));
        try {
            connection.setRequestMethod("POST");
            connection.setDoOutput(true);
            connection.setRequestProperty("Content-Type", "multipart/form-data; boundary=" + boundary);
            connection.setFixedLengthStreamingMode(size + first.length + last.length);
            try (OutputStream out = connection.getOutputStream()) {
                out.write(first);
                long count = copy(input, out, size, progress);
                if (count != size) throw new EOFException("本地文件大小已变化，请重新选择文件");
                out.write(last);
            }
            response(connection, api);
        } finally { connection.disconnect(); }
    }

    @Override public void download(Entry entry, OpenOutput output, long max, Progress progress) throws Exception {
        String api = FILE + "Download";
        Map<String, String> values = fields(api, version(api, 2, 2), "download",
                params("path", array(entry.path), "mode", quote("download")));
        HttpURLConnection connection = open("/webapi/" + endpoint(api) + "?" + formEncode(values));
        try {
            int status = connection.getResponseCode();
            if (status < 200 || status >= 300) throw httpError(status);
            String type = first(connection.getContentType(), "").toLowerCase(Locale.ROOT);
            String disposition = connection.getHeaderField("Content-Disposition");
            long length = connection.getContentLengthLong();
            try (InputStream in = connection.getInputStream()) {
                if (disposition == null && (type.contains("json") || type.contains("text/plain") || type.contains("text/html"))) {
                    String payload = readText(in, 64 * 1024);
                    try { checked(new JSONObject(payload), api); }
                    catch (org.json.JSONException ex) { throw new IOException("DSM 未返回下载文件"); }
                    throw new IOException("DSM 未返回下载文件");
                }
                if (disposition == null) throw new IOException("DSM 未返回有效的文件下载响应");
                if (length > max) throw new IOException("文件超出当前预览大小限制，请使用下载");
                try (OutputStream out = output.open()) {
                    if (out == null) throw new IOException("无法打开目标文件");
                    long count = copy(in, out, max, progress);
                    if (length >= 0 && count != length) throw new EOFException("文件传输中断，请重新下载");
                }
            }
        } finally { connection.disconnect(); }
    }

    @Override public boolean dockerAvailable() { return has(CONTAINER); }
    @Override public boolean dockerImagesAvailable() { return has(IMAGE); }
    @Override public boolean dockerProjectsAvailable() { return has(PROJECT); }

    @Override public List<Container> containers() throws Exception {
        Object payload = call(CONTAINER, 1, Integer.MAX_VALUE, "list",
                params("limit", "-1", "offset", "0", "type", quote("all"))).opt("data");
        List<Container> list = new ArrayList<>();
        if (payload instanceof JSONObject) {
            JSONObject result = (JSONObject) payload;
            JSONArray array = firstArray(result, "containers", "list");
            if (array != null) {
                for (int index = 0; index < array.length(); index++) {
                    JSONObject item = array.optJSONObject(index);
                    if (item != null) addContainer(list, item);
                }
            } else {
                java.util.Iterator<String> keys = result.keys();
                while (keys.hasNext()) {
                    JSONObject item = result.optJSONObject(keys.next());
                    if (item != null) addContainer(list, item);
                }
                if (result.length() > 0 && list.isEmpty() && !result.has("total")) {
                    throw new IOException("DSM 返回的容器列表格式无法识别");
                }
            }
        } else if (payload instanceof JSONArray) {
            JSONArray array = (JSONArray) payload;
            for (int index = 0; index < array.length(); index++) {
                JSONObject item = array.optJSONObject(index);
                if (item != null) addContainer(list, item);
            }
        } else throw new IOException("DSM 返回的容器列表格式无法识别");
        list.sort(Comparator.comparing(item -> item.name.toLowerCase(Locale.ROOT)));
        return list;
    }

    private static void addContainer(List<Container> output, JSONObject item) {
        JSONArray names = item.optJSONArray("Names");
        JSONObject state = item.optJSONObject("State");
        if (state == null) state = item.optJSONObject("state");
        JSONObject config = item.optJSONObject("Config");
        String name = first(item.optString("name"), item.optString("Name"), names == null ? "" : names.optString(0));
        if (name.startsWith("/")) name = name.substring(1);
        if (name.isEmpty()) return;
        String image = first(item.optString("image"), config == null ? "" : config.optString("Image"),
                item.optString("Image"), item.optString("image_name"), "镜像未知");
        String status = first(state == null ? "" : state.optString("Status"), item.optString("status"),
                item.optString("Status"), state == null ? item.optString("state") : "");
        String normalized = status.toLowerCase(Locale.ROOT);
        boolean running = item.optBoolean("running") || (state != null && state.optBoolean("Running"))
                || normalized.equals("running") || normalized.startsWith("up ") || normalized.equals("up");
        boolean stopped = normalized.startsWith("exited") || Arrays.asList("stopped", "created", "dead", "stop").contains(normalized)
                || (normalized.isEmpty() && item.has("running") && !item.optBoolean("running"));
        boolean interim = normalized.startsWith("paused") || normalized.startsWith("restarting")
                || normalized.startsWith("removing");
        String label = interim ? status : running ? "运行中" : stopped ? "已停止" : first(status, "状态未知");
        boolean packageManaged = item.optBoolean("is_package") || !item.optString("package").isEmpty();
        output.add(new Container(name, image, label, running && !interim, (running || stopped) && !interim && !packageManaged));
    }

    @Override public List<String> images() throws Exception {
        JSONObject result = data(call(IMAGE, 1, Integer.MAX_VALUE, "list",
                params("limit", "-1", "offset", "0", "show_dsm", "false")));
        JSONArray values = firstArray(result, "images", "list");
        if (values == null) throw new IOException("DSM 返回的镜像列表格式无法识别");
        List<String> list = new ArrayList<>();
        for (int index = 0; index < values.length(); index++) {
            JSONObject item = values.optJSONObject(index);
            if (item == null) continue;
            String repo = first(item.optString("repository"), item.optString("name"));
            JSONArray tags = firstArray(item, "tags", "RepoTags");
            if (tags != null && tags.length() > 0) {
                for (int tag = 0; tag < tags.length(); tag++) {
                    String value = tags.optString(tag);
                    list.add(repo.isEmpty() || value.startsWith(repo + ":") ? value : repo + ":" + value);
                }
            } else list.add(first(repo, item.optString("id"), "未标记镜像"));
        }
        list.sort(String.CASE_INSENSITIVE_ORDER);
        return list;
    }

    @Override public void control(Container container, String action) throws Exception {
        if (!container.controllable || !Arrays.asList("start", "stop", "restart").contains(action)) {
            throw new IOException("此容器暂不可执行该操作");
        }
        call(CONTAINER, 1, 1, action, params("name", quote(container.name)));
    }

    @Override public ContainerDetail containerDetail(Container container) throws Exception {
        JSONObject root = data(call(CONTAINER, 1, Integer.MAX_VALUE, "get", params("name", quote(container.name))));
        JSONObject details = root.optJSONObject("details");
        if (details == null) details = root;
        JSONObject config = details.optJSONObject("Config");
        JSONObject hostConfig = details.optJSONObject("HostConfig");
        JSONObject state = details.optJSONObject("State");
        if (state == null) state = details.optJSONObject("state");
        String image = first(details.optString("image"), config == null ? "" : config.optString("Image"), container.image);
        String networkMode = first(details.optString("network_mode"),
                hostConfig == null ? "" : hostConfig.optString("NetworkMode"),
                joinNames(details.optJSONArray("network")));
        JSONObject restart = hostConfig == null ? null : hostConfig.optJSONObject("RestartPolicy");
        String restartPolicy = first(details.optString("restart_policy"),
                restart == null ? "" : restart.optString("Name"));
        String uptime = first(details.optString("up_time"),
                state == null ? "" : state.optString("StartedAt"));
        String cpuUsage = formatCpuPercent(details.opt("cpu_usage"), details.opt("cpu"));
        String memoryUsage = formatMemoryUsage(details.opt("memory_usage"), details.opt("memory"),
                details.opt("memory_limit"), details.opt("mem_limit"));
        List<String> ports = parsePorts(details);
        List<String> mounts = parseMounts(details);
        List<String> env = parseEnv(details, config);
        return new ContainerDetail(container.name, image, container.status, networkMode, restartPolicy,
                uptime, cpuUsage, memoryUsage, ports, mounts, env);
    }

    @Override public void deleteContainer(Container container) throws Exception {
        if (!container.controllable) throw new IOException("此容器暂不可删除");
        if (container.running) throw new IOException("请先停止容器后再删除");
        call(CONTAINER, 1, 1, "delete", params("name", quote(container.name), "force", "false"));
    }

    @Override public void pullImage(String repository, String tag) throws Exception {
        validImage(repository, tag);
        call(IMAGE, 1, Integer.MAX_VALUE, "pull", params("repository", quote(repository), "tag", quote(tag)));
    }

    @Override public void deleteImage(String image) throws Exception {
        String[] parsed = splitImage(image);
        validImage(parsed[0], parsed[1]);
        call(IMAGE, 1, Integer.MAX_VALUE, "delete", params("repository", quote(parsed[0]), "tag", quote(parsed[1])));
    }

    static String[] splitImage(String image) throws IOException {
        String value = image == null ? "" : image.trim();
        int slash = value.lastIndexOf('/');
        int colon = value.lastIndexOf(':');
        if (colon > slash) return new String[]{value.substring(0, colon), value.substring(colon + 1)};
        return new String[]{value, "latest"};
    }

    static void validImage(String repository, String tag) throws IOException {
        if (repository.length() > 255 || !repository.matches("(?:[a-z0-9][a-z0-9.-]*(?::[0-9]+)?/)?[a-z0-9][a-z0-9._-]*(?:/[a-z0-9][a-z0-9._-]*)*")) {
            throw new IOException("请输入有效的镜像仓库名称，例如 library/nginx");
        }
        if (!tag.matches("[A-Za-z0-9_][A-Za-z0-9_.-]{0,127}")) throw new IOException("请输入有效的镜像标签");
    }

    @Override public List<Project> projects() throws Exception {
        JSONObject payload = data(call(PROJECT, 1, Integer.MAX_VALUE, "list", params()));
        List<Project> projects = new ArrayList<>();
        JSONArray array = firstArray(payload, "projects", "list");
        if (array != null) {
            for (int index = 0; index < array.length(); index++) {
                JSONObject item = array.optJSONObject(index);
                if (item != null) addProject(projects, item, "");
            }
        } else {
            java.util.Iterator<String> keys = payload.keys();
            while (keys.hasNext()) {
                String key = keys.next();
                JSONObject item = payload.optJSONObject(key);
                if (item != null) addProject(projects, item, key);
            }
            if (payload.length() > 0 && projects.isEmpty() && !payload.has("total")) {
                throw new IOException("DSM 返回的项目列表格式无法识别");
            }
        }
        projects.sort(Comparator.comparing(item -> item.name.toLowerCase(Locale.ROOT)));
        return projects;
    }

    private static void addProject(List<Project> result, JSONObject item, String key) {
        String id = first(item.optString("id"), key);
        String name = item.optString("name");
        if (id.isEmpty() || name.isEmpty()) return;
        String status = first(item.optString("status"), item.optString("state"), "状态未知");
        boolean running = status.equalsIgnoreCase("running");
        boolean stopped = status.equalsIgnoreCase("stopped");
        String path = first(item.optString("path"), item.optString("share_path"));
        List<String> services = new ArrayList<>();
        JSONArray serviceItems = firstArray(item, "services", "containers");
        if (serviceItems != null) {
            for (int index = 0; index < serviceItems.length(); index++) {
                Object entry = serviceItems.opt(index);
                if (entry instanceof String && !((String) entry).isEmpty()) services.add((String) entry);
                else if (entry instanceof JSONObject) {
                    String serviceName = first(((JSONObject) entry).optString("name"),
                            ((JSONObject) entry).optString("service"));
                    if (!serviceName.isEmpty()) services.add(serviceName);
                }
            }
        }
        result.add(new Project(id, name, running ? "运行中" : stopped ? "已停止" : status,
                running, (running || stopped) && !item.optBoolean("is_package"), path, services));
    }

    @Override public void controlProject(Project project, boolean start) throws Exception {
        if (!project.controllable) throw new IOException("此 Compose 项目暂不可执行该操作");
        call(PROJECT, 1, Integer.MAX_VALUE, start ? "start" : "stop", params("id", quote(project.id)));
    }

    @Override public String logs(Container container, int limit) throws Exception {
        int bounded = Math.max(1, Math.min(limit, 500));
        JSONObject result = data(call(LOG, 1, Integer.MAX_VALUE, "get",
                params("name", quote(container.name), "sort_dir", quote("DESC"),
                        "offset", "0", "limit", String.valueOf(bounded))));
        JSONArray values = firstArray(result, "logs", "list");
        if (values == null) throw new IOException("DSM 返回的日志格式无法识别");
        StringBuilder logs = new StringBuilder();
        for (int index = values.length() - 1; index >= 0 && logs.length() < 240000; index--) {
            JSONObject item = values.optJSONObject(index);
            if (item == null) logs.append(values.optString(index));
            else {
                String timestamp = item.optString("created");
                if (!timestamp.isEmpty()) logs.append(timestamp).append("  ");
                logs.append(first(item.optString("text"), item.optString("message"), item.optString("log")));
            }
            logs.append('\n');
        }
        return logs.length() > 240000 ? logs.substring(0, 240000) : logs.toString();
    }

    private static String joinNames(JSONArray items) {
        if (items == null) return "";
        List<String> names = new ArrayList<>();
        for (int index = 0; index < items.length(); index++) {
            Object item = items.opt(index);
            String name = item instanceof String ? (String) item
                    : item instanceof JSONObject ? first(((JSONObject) item).optString("name"), ((JSONObject) item).optString("Name")) : "";
            if (!name.isEmpty()) names.add(name);
        }
        return String.join(", ", names);
    }

    private static String formatCpuPercent(Object primary, Object fallback) {
        double value = parseDouble(primary, parseDouble(fallback, -1));
        if (value < 0) return "";
        return String.format(Locale.ROOT, value >= 10 || value == Math.floor(value) ? "%.0f%%" : "%.1f%%", value);
    }

    private static String formatMemoryUsage(Object usedObj, Object fallbackUsed, Object limitObj, Object fallbackLimit) {
        long used = parseLong(usedObj, parseLong(fallbackUsed, -1));
        long limit = parseLong(limitObj, parseLong(fallbackLimit, -1));
        if (used < 0) return "";
        String usedText = formatBytes(used);
        return limit > 0 ? usedText + " / " + formatBytes(limit) : usedText;
    }

    private static double parseDouble(Object value, double fallback) {
        if (value instanceof Number) return ((Number) value).doubleValue();
        if (value instanceof String) {
            try { return Double.parseDouble(((String) value).trim()); }
            catch (NumberFormatException ignored) { }
        }
        return fallback;
    }

    private static String formatBytes(long bytes) {
        if (bytes < 1024) return bytes + " B";
        String[] units = {"KiB", "MiB", "GiB", "TiB"};
        double amount = bytes / 1024.0;
        int index = 0;
        while (amount >= 1024 && index < units.length - 1) { amount /= 1024; index++; }
        return String.format(Locale.ROOT, amount >= 100 || amount == Math.floor(amount) ? "%.0f %s" : "%.1f %s",
                amount, units[index]);
    }

    private static List<String> parsePorts(JSONObject details) {
        List<String> ports = new ArrayList<>();
        JSONArray bindings = firstArray(details, "port_bindings", "Ports");
        if (bindings == null) return ports;
        for (int index = 0; index < bindings.length(); index++) {
            JSONObject item = bindings.optJSONObject(index);
            if (item == null) continue;
            String host = first(item.optString("host_port"), item.optString("PublicPort"));
            String container = first(item.optString("container_port"), item.optString("PrivatePort"));
            String proto = first(item.optString("type"), item.optString("Type"), "tcp");
            if (!container.isEmpty()) {
                ports.add((host.isEmpty() ? "—" : host) + " → " + container + "/" + proto);
            }
        }
        return ports;
    }

    private static List<String> parseMounts(JSONObject details) {
        List<String> mounts = new ArrayList<>();
        JSONArray bindings = firstArray(details, "volume_bindings", "Mounts");
        if (bindings == null) return mounts;
        for (int index = 0; index < bindings.length(); index++) {
            JSONObject item = bindings.optJSONObject(index);
            if (item == null) continue;
            String host = first(item.optString("host_volume_file"), item.optString("Source"));
            String target = first(item.optString("mount_point"), item.optString("Destination"));
            String type = first(item.optString("type"), item.optBoolean("RW", true) ? "rw" : "ro");
            if (!target.isEmpty()) {
                mounts.add((host.isEmpty() ? target : host + " → " + target) + (type.isEmpty() ? "" : " (" + type + ")"));
            }
        }
        return mounts;
    }

    private static List<String> parseEnv(JSONObject details, JSONObject config) {
        List<String> env = new ArrayList<>();
        JSONArray items = firstArray(details, "env_variables");
        if (items == null && config != null) items = config.optJSONArray("Env");
        if (items == null) return env;
        for (int index = 0; index < items.length(); index++) {
            Object raw = items.opt(index);
            if (raw instanceof String && !((String) raw).isEmpty()) env.add((String) raw);
            else if (raw instanceof JSONObject) {
                JSONObject item = (JSONObject) raw;
                String key = item.optString("key");
                if (!key.isEmpty()) env.add(key + "=" + item.optString("value"));
            }
        }
        return env;
    }

    @Override public void logout() {
        if (sid.isEmpty()) return;
        try { call(AUTH, 3, 6, "logout", params("session", "DSM")); }
        catch (Exception ignored) { }
        finally { sid = ""; token = ""; }
    }

    static void validName(String name) throws IOException {
        if (name.trim().isEmpty() || ".".equals(name) || "..".equals(name) || name.indexOf('/') >= 0
                || name.indexOf('\\') >= 0 || name.chars().anyMatch(Character::isISOControl)) {
            throw new IOException("文件名不能为空，不能含斜线或控制字符");
        }
    }

    static long copy(InputStream in, OutputStream out, long max, Progress indicator) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long count = 0;
        for (int read; (read = in.read(buffer)) != -1;) {
            if (read > max - count) throw new IOException("文件超出大小限制或传输期间发生了变化");
            out.write(buffer, 0, read);
            count += read;
            if (indicator != null) indicator.bytes(count);
        }
        return count;
    }

    static String readText(InputStream in, long max) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        copy(in, buffer, max, null);
        return new String(buffer.toByteArray(), StandardCharsets.UTF_8);
    }

    static String array(String value) { return new JSONArray().put(value).toString(); }
    private static String quote(String value) { return JSONObject.quote(value); }

    private static JSONArray firstArray(JSONObject object, String... keys) {
        for (String key : keys) {
            JSONArray result = object.optJSONArray(key);
            if (result != null) return result;
        }
        return null;
    }

    static String first(String... values) {
        for (String value : values) if (value != null && !value.isEmpty()) return value;
        return "";
    }

    private static Map<String, String> params(String... pairs) {
        Map<String, String> values = new LinkedHashMap<>();
        for (int index = 0; index < pairs.length; index += 2) values.put(pairs[index], pairs[index + 1]);
        return values;
    }

    private static String formEncode(Map<String, String> values) throws IOException {
        StringBuilder out = new StringBuilder();
        for (Map.Entry<String, String> value : values.entrySet()) {
            if (out.length() != 0) out.append('&');
            out.append(URLEncoder.encode(value.getKey(), "UTF-8")).append('=')
                    .append(URLEncoder.encode(value.getValue(), "UTF-8"));
        }
        return out.toString();
    }
}
