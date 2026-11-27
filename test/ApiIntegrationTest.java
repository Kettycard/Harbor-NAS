package io.harbornas.mobile;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import javax.net.ssl.KeyManagerFactory;
import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyStore;
import java.security.cert.X509Certificate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

final class ApiIntegrationTest {
    private static final String FILE = "SYNO.FileStation.";
    private static final String AUTH = "SYNO.API.Auth";
    private static final String UTILIZATION = "SYNO.Core.System.Utilization";
    private static final String NETWORK = "SYNO.DSM.Network";
    private static final String STORAGE = "SYNO.Storage.CGI.Storage";
    private static final String SID = "test-session-1";
    private static final String TOKEN = "test-token";
    private static final String FOLDER = "/资料";
    private static final String TEST_PATH = FOLDER + "/测试 #1,%.txt";
    private static final byte[] PAYLOAD = "本地接口测试 ✓".getBytes(StandardCharsets.UTF_8);
    private static int assertions;

    private abstract static class Fixture implements AutoCloseable {
        final HttpServer server;
        final URI base;
        final AtomicReference<Throwable> error = new AtomicReference<>();

        Fixture() throws IOException { this(null); }

        Fixture(SSLContext tls) throws IOException {
            InetSocketAddress address = new InetSocketAddress("127.0.0.1", 0);
            if (tls == null) {
                server = HttpServer.create(address, 0);
            } else {
                HttpsServer https = HttpsServer.create(address, 0);
                https.setHttpsConfigurator(new HttpsConfigurator(tls));
                server = https;
            }
            server.createContext("/webapi/", exchange -> {
                try { handler(exchange); }
                catch (Throwable failure) {
                    error.set(failure);
                    exchange.sendResponseHeaders(500, -1);
                } finally { exchange.close(); }
            });
            server.start();
            base = URI.create((tls == null ? "http" : "https") + "://127.0.0.1:" + server.getAddress().getPort());
        }

        abstract void handler(HttpExchange exchange) throws Exception;

        DsmNas login(String otp) throws Exception {
            return DsmNas.signIn(base, "测试+user", "p&ss=+%", otp, true, null);
        }

        @Override public void close() {
            server.stop(0);
            if (error.get() != null) throw new AssertionError("Unexpected HTTP request", error.get());
        }
    }

    public static void main(String[] args) throws Exception {
        addressTests();
        networkTests();
        certificateTests(args[0]);
        demoTests();
        System.out.println("Passed " + assertions + " checks against a local DSM fixture and demo backend.");
    }

    private static void addressTests() throws Exception {
        expect("https://nas.example.com:5001", DsmNas.address(" nas.example.com:5001/ ", false).toString());
        expect("https://[2001:db8::1]:5001", DsmNas.address("[2001:db8::1]:5001", false).toString());
        expect("https://nas.example.com:5000", DsmNas.address("nas.example.com:5000", true).toString());
        expect("http://[2001:db8::1]:5000", DsmNas.address("HTTP://[2001:db8::1]:5000/", true).toString());
        fails(IOException.class, () -> DsmNas.address("http://nas.example.com", false));
        fails(IOException.class, () -> DsmNas.address("https://nas.example.com/path", false));
        fails(IOException.class, () -> DsmNas.address("https://name:pwd@nas.example.com", false));
        fails(IOException.class, () -> DsmNas.address("https://nas.example.com:65536", false));
        fails(IOException.class, () -> DsmNas.address("ftp://nas.example.com", true));
        fails(IOException.class, () -> DsmNas.address("relative/https://nas.example.com", true));
    }

    private static void certificateTests(String keyPath) throws Exception {
        char[] password = "harbor-test".toCharArray();
        KeyStore keys = KeyStore.getInstance("PKCS12");
        try (var in = Files.newInputStream(Path.of(keyPath))) {
            keys.load(in, password);
        }
        X509Certificate other = (X509Certificate) keys.getCertificate("other");
        keys.deleteEntry("other");
        KeyManagerFactory manager = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        manager.init(keys, password);
        SSLContext tls = SSLContext.getInstance("TLS");
        tls.init(manager.getKeyManagers(), null, null);
        AtomicInteger requests = new AtomicInteger();
        try (Fixture fixture = new Fixture(tls) {
            @Override void handler(HttpExchange exchange) throws Exception {
                requests.incrementAndGet();
                Map<String, String> fields = request(exchange);
                if ("query".equals(fields.get("method"))) {
                    expect(null, fields.get("passwd"));
                    send(exchange, ok(json(AUTH, json("path", "auth.cgi", "minVersion", 3, "maxVersion", 6))));
                } else if ("login".equals(fields.get("method"))) {
                    expect("secret", fields.get("passwd"));
                    send(exchange, ok(json("sid", SID)));
                } else {
                    expect("logout", fields.get("method"));
                    expect(SID, fields.get("_sid"));
                    send(exchange, ok(new JSONObject()));
                }
            }
        }) {
            fails(SSLException.class, () -> DsmNas.signIn(fixture.base, "user", "secret", "", false, null));
            DsmNas.CertificateApproval approval = fails(DsmNas.CertificateApproval.class,
                    () -> DsmNas.signIn(fixture.base, "user", "secret", "", true, null));
            expect(keys.getCertificate("dsm"), approval.certificate);
            expect(true, approval.fingerprint.matches("(?:[0-9A-F]{2}:){31}[0-9A-F]{2}"));
            fails(SSLException.class, () -> DsmNas.signIn(fixture.base, "user", "secret", "", true, other));
            expect(0, requests.get());
            DsmNas.signIn(fixture.base, "user", "secret", "", true, approval.certificate).logout();
            expect(3, requests.get());
        }
    }

    private static void networkTests() throws Exception {
        AtomicBoolean clean = new AtomicBoolean();
        AtomicBoolean logout = new AtomicBoolean();
        AtomicBoolean expired = new AtomicBoolean();
        AtomicBoolean redirect = new AtomicBoolean();
        AtomicBoolean partialUsage = new AtomicBoolean();
        AtomicBoolean networkDenied = new AtomicBoolean();
        AtomicBoolean rebootCalled = new AtomicBoolean();
        AtomicBoolean deletedContainer = new AtomicBoolean();
        AtomicBoolean deletedImage = new AtomicBoolean();
        try (Fixture fixture = new Fixture() {
            @Override void handler(HttpExchange exchange) throws Exception {
                Map<String, String> args = request(exchange);
                String api = args.get("api"), method = args.get("method");
                if (api.equals("SYNO.API.Info")) {
                    expect("GET", exchange.getRequestMethod());
                    expect("/webapi/query.cgi", exchange.getRequestURI().getPath());
                    JSONObject endpoints = new JSONObject();
                    for (String name : args.get("query").split(",")) {
                        String path = name.equals(AUTH) ? "auth.cgi" : name.equals(FILE + "Download") ? "FileStation/download.cgi" : "entry.cgi";
                        int min = name.equals("SYNO.DSM.Info") || name.equals(NETWORK) ? 2 : 1;
                        int max = name.equals(UTILIZATION) ? 1 : name.equals(NETWORK) ? 2 : 6;
                        endpoints.put(name, json("path", path, "minVersion", min, "maxVersion", max));
                    }
                    send(exchange, ok(endpoints));
                    return;
                }
                if (api.equals(AUTH) && method.equals("login")) {
                    expect("POST", exchange.getRequestMethod());
                    expect(null, exchange.getRequestURI().getRawQuery());
                    expect("测试+user", args.get("account"));
                    expect("p&ss=+%", args.get("passwd"));
                    expect("6", args.get("version"));
                    expect("yes", args.get("enable_syno_token"));
                    if (!"123456".equals(args.get("otp_code"))) { send(exchange, error(403)); return; }
                    send(exchange, ok(json("sid", SID, "synotoken", TOKEN)));
                    return;
                }
                expect(SID, args.get("_sid"));
                expect(TOKEN, args.get("SynoToken"));
                expect("id=" + SID, exchange.getRequestHeaders().getFirst("Cookie"));
                expect(TOKEN, exchange.getRequestHeaders().getFirst("X-SYNO-TOKEN"));
                switch (api) {
                    case AUTH:
                        expect("logout", method);
                        logout.set(true);
                        send(exchange, ok(new JSONObject()));
                        return;
                    case "SYNO.DSM.Info":
                        expect("getinfo", method);
                        expect("2", args.get("version"));
                        send(exchange, ok(json("model", "DS923+", "version_string", "DSM 7.2")));
                        return;
                    case "SYNO.Core.System":
                        if ("reboot".equals(method)) {
                            rebootCalled.set(true);
                            send(exchange, ok(new JSONObject()));
                            return;
                        }
                        send(exchange, ok(json("hostname", "Lab-NAS", "up_time", "3661", "sys_temp", 39, "ram_size", 8192)));
                        return;
                    case UTILIZATION:
                        expect("get", method);
                        expect("1", args.get("version"));
                        if (expired.get()) { send(exchange, error(119)); return; }
                        if (partialUsage.get()) {
                            send(exchange, ok(json("cpu", json("user_load", 12),
                                    "network", new JSONArray().put(json("device", "total", "rx", 0)))));
                            return;
                        }
                        send(exchange, ok(json("cpu", json("user_load", 12, "system_load", 8, "other_load", 3),
                                "memory", json("real_usage", 48, "total_real", 8388608L, "avail_real", 4194304L,
                                        "cached", 1048576L, "buffer", 262144L),
                                "network", new JSONArray().put(json("device", "eth0", "rx", 55, "tx", 25))
                                        .put(json("device", "total", "rx", 12345678901L, "tx", 675)))));
                        return;
                    case NETWORK:
                        expect("list", method);
                        expect("2", args.get("version"));
                        if (networkDenied.get()) { send(exchange, error(105)); return; }
                        JSONObject mainLink = json("id", "ovs_eth0", "status", "connected", "speed", 2500,
                                "ip", new JSONArray().put(json("address", "192.0.2.15", "mask", "255.255.255.0", "gateway", "192.0.2.1")),
                                "ipv6", new JSONArray().put(json("address", "2001:db8::15")));
                        JSONObject inactiveLink = json("id", "eth1",
                                "ip", new JSONArray().put(json("address", "0.0.0.0")));
                        send(exchange, ok(json("interfaces", new JSONArray().put(mainLink).put(inactiveLink))));
                        return;
                    case STORAGE:
                        expect("load_info", method);
                        expect("1", args.get("version"));
                        send(exchange, ok(json("volumes", new JSONArray()
                                        .put(json("display_name", "存储卷 1", "status", "normal", "fs_type", "btrfs",
                                                "size", json("total", "4000000000000", "used", "1500000000000")))
                                        .put(json("id", "volume_2", "status", "degraded", "fs_type", "ext4",
                                                "size", json("total", 2000000000000L, "used", 500000000000L))),
                                "disks", new JSONArray().put(json("name", "硬盘 1", "model", "WD40EFZX", "status", "normal", "temp", 35)))));
                        return;
                    case FILE + "List":
                        if (redirect.get()) {
                            exchange.getResponseHeaders().set("Location", "https://example.invalid/");
                            exchange.sendResponseHeaders(302, -1);
                            return;
                        }
                        if (expired.get()) { send(exchange, error(119)); return; }
                        if (method.equals("list_share")) {
                            expect("[\"volume_status\"]", args.get("additional"));
                            JSONObject volume = json("totalspace", 1000, "freespace", 400);
                            send(exchange, ok(json("total", 1, "shares", new JSONArray().put(
                                    item(FOLDER, "资料", true).put("additional", json("volume_status", volume))))));
                        } else {
                            expect(JSONObject.quote(FOLDER), args.get("folder_path"));
                            expect("mtime", args.get("sort_by"));
                            expect("desc", args.get("sort_direction"));
                            send(exchange, ok(json("total", 105, "files", new JSONArray().put(item(TEST_PATH, "测试 #1,%.txt", false)))));
                        }
                        return;
                    case FILE + "Search":
                        switch (method) {
                            case "start":
                                expect(DsmNas.array(FOLDER), args.get("folder_path"));
                                expect(JSONObject.quote("测试*"), args.get("pattern"));
                                send(exchange, ok(json("taskid", "search-1")));
                                return;
                            case "list":
                                expect(JSONObject.quote("search-1"), args.get("taskid"));
                                send(exchange, ok(json("finished", true, "total", 1,
                                        "files", new JSONArray().put(item(TEST_PATH, "测试 #1,%.txt", false)))));
                                return;
                            case "clean":
                                clean.set(true);
                                send(exchange, ok(new JSONObject()));
                                return;
                            default: throw new AssertionError(method);
                        }
                    case FILE + "Rename":
                        expect(DsmNas.array(TEST_PATH), args.get("path"));
                        expect(DsmNas.array("新名称.txt"), args.get("name"));
                        send(exchange, ok(new JSONObject()));
                        return;
                    case FILE + "CreateFolder":
                        expect(DsmNas.array(FOLDER), args.get("folder_path"));
                        expect("false", args.get("force_parent"));
                        send(exchange, ok(new JSONObject()));
                        return;
                    case FILE + "Delete":
                    case FILE + "CopyMove":
                        if (method.equals("start")) {
                            expect(DsmNas.array(TEST_PATH), args.get("path"));
                            if (api.endsWith("CopyMove")) {
                                expect(JSONObject.quote("/另一处"), args.get("dest_folder_path"));
                                expect("true", args.get("remove_src"));
                                expect(null, args.get("overwrite"));
                            }
                            send(exchange, ok(json("taskid", "async-1")));
                        } else {
                            expect("status", method);
                            expect(JSONObject.quote("async-1"), args.get("taskid"));
                            send(exchange, ok(json("finished", true)));
                        }
                        return;
                    case FILE + "Sharing":
                        expect("3", args.get("version"));
                        expect(JSONObject.quote("2070-01-01"), args.get("date_expired"));
                        expect(JSONObject.quote("key"), args.get("password"));
                        send(exchange, ok(json("links", new JSONArray().put(json("url", "https://nas.example.com/fbsharing/Test", "error", 0)))));
                        return;
                    case FILE + "Upload":
                        expect("3", args.get("version"));
                        expect(FOLDER, args.get("path"));
                        expect(null, args.get("overwrite"));
                        expect("上传.txt", args.get("filename"));
                        expect(new String(PAYLOAD, StandardCharsets.UTF_8), args.get("file"));
                        send(exchange, ok(new JSONObject()));
                        return;
                    case FILE + "Download":
                        expect("GET", exchange.getRequestMethod());
                        expect("/webapi/FileStation/download.cgi", exchange.getRequestURI().getPath());
                        expect(DsmNas.array(TEST_PATH), args.get("path"));
                        if (expired.get()) { send(exchange, error(119)); return; }
                        exchange.getResponseHeaders().set("Content-Type", "application/octet-stream");
                        exchange.getResponseHeaders().set("Content-Disposition", "attachment; filename=fixture.txt");
                        exchange.sendResponseHeaders(200, PAYLOAD.length);
                        exchange.getResponseBody().write(PAYLOAD);
                        return;
                    case "SYNO.Docker.Container":
                        if ("list".equals(method)) {
                            send(exchange, ok(json("containers", new JSONArray()
                                    .put(json("name", "redis", "image", "redis:7", "status", "RUNNING"))
                                    .put(json("Name", "/paused", "Config", json("Image", "nginx:1"), "State",
                                            json("Status", "paused", "Running", true)))
                                    .put(json("name", "db", "status", "stopped")))));
                        } else if ("get".equals(method)) {
                            expect(JSONObject.quote("redis"), args.get("name"));
                            send(exchange, ok(json("details", json("image", "redis:7", "network_mode", "bridge",
                                    "restart_policy", "always", "up_time", "2天", "cpu_usage", 1.5,
                                    "memory_usage", 67108864L, "memory_limit", 1073741824L,
                                    "port_bindings", new JSONArray().put(json("host_port", "6379", "container_port", "6379", "type", "tcp")),
                                    "volume_bindings", new JSONArray().put(json("host_volume_file", "/docker/redis", "mount_point", "/data", "type", "rw")),
                                    "env_variables", new JSONArray().put(json("key", "TZ", "value", "Asia/Shanghai"))))));
                        } else if ("delete".equals(method)) {
                            expect(JSONObject.quote("db"), args.get("name"));
                            deletedContainer.set(true);
                            send(exchange, ok(new JSONObject()));
                        } else {
                            expect("1", args.get("version"));
                            expect("restart", method);
                            expect(JSONObject.quote("redis"), args.get("name"));
                            send(exchange, ok(new JSONObject()));
                        }
                        return;
                    case "SYNO.Docker.Image":
                        if ("pull".equals(method)) {
                            expect(JSONObject.quote("library/nginx"), args.get("repository"));
                            expect(JSONObject.quote("stable"), args.get("tag"));
                            send(exchange, ok(new JSONObject()));
                        } else if ("delete".equals(method)) {
                            expect(JSONObject.quote("nginx"), args.get("repository"));
                            expect(JSONObject.quote("stable"), args.get("tag"));
                            deletedImage.set(true);
                            send(exchange, ok(new JSONObject()));
                        } else {
                            send(exchange, ok(json("images", new JSONArray().put(json("repository", "nginx",
                                    "tags", new JSONArray().put("stable").put("latest"))))));
                        }
                        return;
                    case "SYNO.Docker.Project":
                        if (method.equals("list")) {
                            send(exchange, ok(json("uuid-1", json("id", "uuid-1", "name", "Stack", "status", "RUNNING",
                                    "path", "/docker/stack", "services", new JSONArray().put("web").put("db")))));
                        } else {
                            expect("stop", method);
                            expect(JSONObject.quote("uuid-1"), args.get("id"));
                            send(exchange, ok(new JSONObject()));
                        }
                        return;
                    case "SYNO.Docker.Container.Log":
                        expect("get", method);
                        expect(JSONObject.quote("redis"), args.get("name"));
                        expect("500", args.get("limit"));
                        send(exchange, ok(json("logs", new JSONArray().put(json("created", "date", "text", "ready")))));
                        return;
                    default: throw new AssertionError(api);
                }
            }
        }) {
            IOException httpBlocked = fails(IOException.class,
                    () -> DsmNas.signIn(fixture.base, "user", "secret", "", false, null));
            expect("使用 HTTP 地址前，请开启兼容连接", httpBlocked.getMessage());
            DsmNas.DsmError otp = fails(DsmNas.DsmError.class, () -> fixture.login(""));
            expect(403, otp.code);
            DsmNas nas = fixture.login("123456");
            Nas.Device device = nas.device();
            expect("Lab-NAS", device.name);
            expect("DS923+", device.model);
            expect("1小时 1分", device.uptime);
            expect(39, device.temperatureC);
            expect(8192L * 1024 * 1024, device.memoryTotalBytes);
            Nas.Usage usage = nas.usage();
            expect(23, usage.cpuPercent);
            expect(48, usage.memoryPercent);
            expect(12345678901L, usage.receiveBytesPerSecond);
            expect(675L, usage.sendBytesPerSecond);
            List<Nas.NetworkInterface> links = nas.networkInterfaces();
            expect(1, links.size());
            expect("ovs_eth0", links.get(0).name);
            expect(List.of("192.0.2.15", "2001:db8::15"), links.get(0).addresses);
            expect("已连接 · 2500 Mbps · 子网 255.255.255.0 · 网关 192.0.2.1", links.get(0).details);
            Nas.StorageSummary storage = nas.storage();
            expect(2, storage.volumes.size());
            expect("存储卷 1", storage.volumes.get(0).name);
            expect(true, storage.volumes.get(0).healthy);
            expect(2500000000000L, storage.volumes.get(0).freeBytes);
            expect(false, storage.volumes.get(1).healthy);
            expect("降级", storage.volumes.get(1).status);
            expect(1, storage.disks.size());
            expect(35, storage.disks.get(0).temperatureC);
            expect(true, nas.powerControlAvailable());
            nas.powerControl(true);
            expect(true, rebootCalled.get());
            partialUsage.set(true);
            Nas.Usage partial = nas.usage();
            expect(-1, partial.cpuPercent);
            expect(-1, partial.memoryPercent);
            expect(0L, partial.receiveBytesPerSecond);
            expect(-1L, partial.sendBytesPerSecond);
            networkDenied.set(true);
            DsmNas.DsmError denied = fails(DsmNas.DsmError.class, nas::networkInterfaces);
            expect(105, denied.code);
            expect(false, denied.sessionExpired());
            Nas.Entry share = nas.files("", 0, "name", false).entries.get(0);
            expect(400L, share.free);
            Nas.Page page = nas.files(FOLDER, 0, "mtime", true);
            expect(true, page.more);
            Nas.Entry file = page.entries.get(0);
            expect(TEST_PATH, file.path);
            expect(1, nas.search("", "测试*").entries.size());
            expect(true, clean.get());
            nas.mkdir(FOLDER, "子目录");
            nas.rename(file, "新名称.txt");
            nas.copyMove(file, "/另一处", true);
            nas.delete(file);
            expect("https://nas.example.com/fbsharing/Test", nas.share(file, "key", "2070-01-01"));
            nas.upload(FOLDER, "上传.txt", new ByteArrayInputStream(PAYLOAD), PAYLOAD.length, null);
            ByteArrayOutputStream destination = new ByteArrayOutputStream();
            nas.download(file, () -> destination, 1000, null);
            expect(new String(PAYLOAD, StandardCharsets.UTF_8), destination.toString(StandardCharsets.UTF_8.name()));
            fails(IOException.class, () -> nas.download(file, () -> { throw new AssertionError("Destination opened too early"); }, 5, null));
            expect(true, nas.dockerAvailable());
            expect(List.of("nginx:latest", "nginx:stable"), nas.images());
            nas.pullImage("library/nginx", "stable");
            nas.deleteImage("nginx:stable");
            expect(true, deletedImage.get());
            List<Nas.Container> containers = nas.containers();
            expect(false, containers.get(1).controllable);
            expect(true, containers.get(2).running);
            Nas.ContainerDetail detail = nas.containerDetail(containers.get(2));
            expect("bridge", detail.networkMode);
            expect("1.5%", detail.cpuUsage);
            expect(List.of("6379 → 6379/tcp"), detail.ports);
            expect(List.of("/docker/redis → /data (rw)"), detail.mounts);
            expect(List.of("TZ=Asia/Shanghai"), detail.env);
            expect("date  ready\n", nas.logs(containers.get(2), 500));
            nas.control(containers.get(2), "restart");
            nas.deleteContainer(containers.get(0));
            expect(true, deletedContainer.get());
            fails(IOException.class, () -> nas.deleteContainer(containers.get(2)));
            Nas.Project project = nas.projects().get(0);
            expect(true, project.running);
            expect("/docker/stack", project.path);
            expect(List.of("web", "db"), project.services);
            nas.controlProject(project, false);
            redirect.set(true);
            fails(IOException.class, () -> nas.files("", 0, "name", false));
            redirect.set(false);
            expired.set(true);
            expect(true, fails(DsmNas.DsmError.class, nas::usage).sessionExpired());
            DsmNas.DsmError failure = fails(DsmNas.DsmError.class,
                    () -> nas.download(file, () -> { throw new AssertionError("Error was opened as a file"); }, 10, null));
            expect(true, failure.sessionExpired());
            nas.logout();
            expect(true, logout.get());
        }
    }

    private static void demoTests() throws Exception {
        DemoNas demo = new DemoNas();
        expect(4, demo.files("", 0, "name", false).entries.size());
        demo.mkdir("/documents", "测试");
        demo.upload("/documents/测试", "内容.txt", new ByteArrayInputStream(PAYLOAD), PAYLOAD.length, null);
        Nas.Entry file = demo.search("/documents", "内容").entries.get(0);
        demo.copyMove(file, "/backup", false);
        fails(IOException.class, () -> demo.copyMove(file, "/backup", false));
        demo.rename(file, "新名称.txt");
        Nas.Entry renamed = demo.search("/documents", "新名称").entries.get(0);
        demo.delete(renamed);
        expect(0, demo.search("/documents", "新名称").entries.size());
        expect(1, demo.search("/backup", "内容").entries.size());
        demo.controlProject(demo.projects().get(0), false);
        expect(false, demo.projects().get(0).running);
        demo.pullImage("nginx", "stable");
        expect(true, demo.images().contains("nginx:stable"));
        demo.deleteImage("nginx:stable");
        expect(false, demo.images().contains("nginx:stable"));
        expect(2, demo.storage().volumes.size());
        expect(3, demo.storage().disks.size());
        expect(46, demo.usage().memoryPercent);
        expect("host", demo.containerDetail(demo.containers().get(0)).networkMode);
        demo.deleteContainer(demo.containers().get(2));
        expect(2, demo.containers().size());
    }

    private static Map<String, String> request(HttpExchange exchange) throws Exception {
        Map<String, String> arguments = new HashMap<>();
        String query = exchange.getRequestURI().getRawQuery();
        if (query != null) decode(arguments, query);
        byte[] bytes = exchange.getRequestBody().readAllBytes();
        String header = exchange.getRequestHeaders().getFirst("Content-Type");
        if (header == null) return arguments;
        String body = new String(bytes, StandardCharsets.UTF_8);
        if (header.startsWith("multipart/form-data; boundary=")) {
            expect(String.valueOf(bytes.length), exchange.getRequestHeaders().getFirst("Content-Length"));
            String boundary = header.substring(header.indexOf("boundary=") + 9);
            String[] parts = body.split("--" + boundary);
            for (int index = 1; index < parts.length - 1; index++) {
                String part = parts[index];
                int nameStart = part.indexOf("name=\"") + 6;
                String name = part.substring(nameStart, part.indexOf('"', nameStart));
                int separator = part.indexOf("\r\n\r\n");
                if (name.equals("file")) {
                    expect(parts.length - 2, index);
                    int filenameStart = part.indexOf("filename=\"") + 10;
                    arguments.put("filename", part.substring(filenameStart, part.indexOf('"', filenameStart)));
                }
                arguments.put(name, part.substring(separator + 4, part.length() - 2));
            }
        } else decode(arguments, body);
        return arguments;
    }

    private static void decode(Map<String, String> arguments, String body) {
        for (String pair : body.split("&")) {
            String[] halves = pair.split("=", 2);
            if (halves.length == 2) arguments.put(URLDecoder.decode(halves[0], StandardCharsets.UTF_8),
                    URLDecoder.decode(halves[1], StandardCharsets.UTF_8));
        }
    }

    private static JSONObject item(String path, String name, boolean folder) {
        return json("path", path, "name", name, "isdir", folder,
                "additional", json("size", PAYLOAD.length, "time", json("mtime", 100)));
    }

    private static JSONObject json(Object... fields) {
        JSONObject result = new JSONObject();
        try {
            for (int index = 0; index < fields.length; index += 2) result.put((String) fields[index], fields[index + 1]);
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
        return result;
    }

    private static JSONObject ok(JSONObject data) { return json("success", true, "data", data); }
    private static JSONObject error(int code) { return json("success", false, "error", json("code", code)); }

    private static void send(HttpExchange exchange, JSONObject data) throws IOException {
        byte[] bytes = data.toString().getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json; charset=utf-8");
        exchange.sendResponseHeaders(200, bytes.length);
        exchange.getResponseBody().write(bytes);
    }

    private interface Check { void run() throws Exception; }

    private static <T extends Exception> T fails(Class<T> type, Check scenario) throws Exception {
        try { scenario.run(); }
        catch (Exception caught) {
            if (!type.isInstance(caught)) throw caught;
            assertions++;
            return type.cast(caught);
        }
        throw new AssertionError("Expected " + type.getSimpleName());
    }

    private static synchronized void expect(Object expected, Object real) {
        if (!java.util.Objects.equals(expected, real)) throw new AssertionError("Expected " + expected + " but got " + real);
        assertions++;
    }
}
