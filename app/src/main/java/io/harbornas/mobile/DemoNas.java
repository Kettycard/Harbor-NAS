package io.harbornas.mobile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

final class DemoNas implements Nas {
    private static final long TIB = 1L << 40;
    private static final long MAX_DEMO_UPLOAD = 8 * 1024 * 1024;
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final Map<String, Container> services = new LinkedHashMap<>();
    private final List<String> extraImages = new ArrayList<>();
    private boolean projectRunning = true;

    private static final class Node {
        final byte[] content;
        final long modified;
        Node(byte[] content, long modified) {
            this.content = content;
            this.modified = modified;
        }
    }

    DemoNas() {
        put("/documents", null);
        put("/media", null);
        put("/docker", null);
        put("/backup", null);
        put("/documents/项目档案", null);
        put("/documents/项目档案/阶段记录.md", "# 阶段记录\n\n资料已归档。");
        put("/documents/NAS 使用说明.md", "# 港湾 NAS\n\n这是演示服务器。\n\n你可以浏览目录、预览本文、上传、下载并尝试重命名。退出演示后，变更会自动清除。");
        put("/documents/网络配置.txt", "NAS 网络配置示例\n\n地址：nas.example.com\n协议：HTTPS\n端口：5001\n");
        put("/media/摄影", null);
        put("/media/片单.txt", "待看\n\n- 海边的曼彻斯特\n- 完美的日子\n");
        put("/backup/备份记录.txt", "[04:30] 备份任务完成\n[04:31] 校验通过\n");
        put("/docker/compose.yaml", "services:\n  jellyfin:\n    image: jellyfin/jellyfin:latest\n  redis:\n    image: redis:7-alpine\n");
        services.put("jellyfin", new Container("jellyfin", "jellyfin/jellyfin:latest", "运行中", true, true));
        services.put("redis", new Container("redis", "redis:7-alpine", "运行中", true, true));
        services.put("portainer", new Container("portainer", "portainer/portainer-ce:lts", "已停止", false, true));
    }

    private void put(String path, String text) {
        nodes.put(path, new Node(text == null ? null : text.getBytes(StandardCharsets.UTF_8),
                Instant.now().getEpochSecond()));
    }

    @Override public Device device() { return new Device("Home NAS", "DS923+", "7.2.2"); }

    @Override public Usage usage() { return new Usage(34, 2457600, 327680); }

    @Override public List<NetworkInterface> networkInterfaces() {
        return Collections.singletonList(new NetworkInterface("LAN 1",
                Collections.singletonList("192.0.2.24")));
    }

    @Override public Page files(String folder, int offset, String sort, boolean descending) throws Exception {
        if (!folder.isEmpty()) requireFolder(folder);
        List<Entry> entries = new ArrayList<>();
        for (String path : nodes.keySet()) {
            if (parent(path).equals(folder)) entries.add(entry(path));
        }
        Comparator<Entry> order;
        switch (sort) {
            case "size": order = Comparator.comparingLong(item -> item.size); break;
            case "mtime": order = Comparator.comparingLong(item -> item.modified); break;
            default: order = Comparator.comparing(item -> item.name, String.CASE_INSENSITIVE_ORDER); break;
        }
        if (descending) order = order.reversed();
        entries.sort(Comparator.<Entry, Boolean>comparing(item -> !item.folder).thenComparing(order));
        int start = Math.min(offset, entries.size());
        int end = Math.min(start + 100, entries.size());
        return new Page(new ArrayList<>(entries.subList(start, end)), end < entries.size());
    }

    @Override public Page search(String folder, String pattern) {
        List<Entry> results = new ArrayList<>();
        StringBuilder regex = new StringBuilder("(?iu)");
        if (!pattern.contains("*") && !pattern.contains("?")) regex.append(".*");
        for (int index = 0; index < pattern.length(); index++) {
            char character = pattern.charAt(index);
            if (character == '*') regex.append(".*");
            else if (character == '?') regex.append('.');
            else regex.append(java.util.regex.Pattern.quote(String.valueOf(character)));
        }
        if (!pattern.contains("*") && !pattern.contains("?")) regex.append(".*");
        for (String path : nodes.keySet()) {
            if (!path.startsWith(folder + "/")) continue;
            Entry entry = entry(path);
            if (entry.name.matches(regex.toString())) results.add(entry);
        }
        int end = Math.min(200, results.size());
        return new Page(new ArrayList<>(results.subList(0, end)), end < results.size());
    }

    @Override public void mkdir(String folder, String name) throws Exception {
        DsmNas.validName(name);
        put(available(folder, name), null);
    }

    @Override public void rename(Entry entry, String name) throws Exception {
        DsmNas.validName(name);
        if (!name.equals(entry.name)) relocate(entry, available(parent(entry.path), name), true);
    }

    @Override public void delete(Entry entry) throws Exception {
        if (!nodes.containsKey(entry.path)) throw new IOException("文件或目录不存在");
        nodes.keySet().removeIf(path -> inside(path, entry.path));
    }

    @Override public void copyMove(Entry entry, String destination, boolean move) throws Exception {
        if (inside(destination, entry.path)) throw new IOException("请选择其他目标目录");
        relocate(entry, available(destination, entry.name), move);
    }

    private void relocate(Entry entry, String path, boolean move) throws Exception {
        if (!nodes.containsKey(entry.path)) throw new IOException("文件或目录不存在");
        Map<String, Node> copies = new LinkedHashMap<>();
        for (Map.Entry<String, Node> item : nodes.entrySet()) {
            if (inside(item.getKey(), entry.path)) {
                copies.put(path + item.getKey().substring(entry.path.length()), item.getValue());
            }
        }
        if (move) delete(entry);
        nodes.putAll(copies);
    }

    @Override public String share(Entry entry, String password, String expiry) throws Exception {
        throw new IOException("连接实际 NAS 后可以创建分享链接");
    }

    @Override public void upload(String folder, String name, InputStream input, long size, Progress progress) throws Exception {
        DsmNas.validName(name);
        String path = available(folder, name);
        if (size > MAX_DEMO_UPLOAD) throw new IOException("演示模式支持上传不超过 8 MiB 的文件");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DsmNas.copy(input, out, MAX_DEMO_UPLOAD, progress);
        nodes.put(path, new Node(out.toByteArray(), Instant.now().getEpochSecond()));
    }

    @Override public void download(Entry entry, OpenOutput output, long max, Progress progress) throws Exception {
        Node node = nodes.get(entry.path);
        if (node == null || node.content == null) throw new IOException("此演示文件不可下载");
        if (node.content.length > max) throw new IOException("文件超出当前预览大小限制，请使用下载");
        try (OutputStream out = output.open()) {
            if (out == null) throw new IOException("无法打开目标文件");
            DsmNas.copy(new ByteArrayInputStream(node.content), out, max, progress);
        }
    }

    @Override public boolean dockerAvailable() { return true; }
    @Override public boolean dockerImagesAvailable() { return true; }
    @Override public boolean dockerProjectsAvailable() { return true; }
    @Override public List<Container> containers() { return new ArrayList<>(services.values()); }

    @Override public List<String> images() {
        List<String> images = new ArrayList<>();
        for (Container container : services.values()) images.add(container.image);
        images.addAll(extraImages);
        return images;
    }

    @Override public void pullImage(String repository, String tag) throws Exception {
        DsmNas.validImage(repository, tag);
        String image = repository + ":" + tag;
        if (!images().contains(image)) extraImages.add(image);
    }

    @Override public List<Project> projects() {
        return java.util.Collections.singletonList(new Project("media-stack", "media-stack",
                projectRunning ? "运行中" : "已停止", projectRunning, true));
    }

    @Override public void controlProject(Project project, boolean start) {
        projectRunning = start;
        control(services.get("jellyfin"), start ? "start" : "stop");
    }

    @Override public void control(Container container, String action) {
        boolean start = !action.equals("stop");
        services.put(container.name, new Container(container.name, container.image,
                start ? "运行中" : "已停止", start, true));
    }

    @Override public String logs(Container container) {
        return "08:30:10  " + container.name + " 载入配置\n08:30:11  服务初始化完成\n"
                + (container.running ? "08:30:12  服务已就绪\n" : "09:19:45  服务已停止\n");
    }

    @Override public void logout() { }

    private Entry entry(String path) {
        Node node = nodes.get(path);
        String name = path.substring(path.lastIndexOf('/') + 1);
        boolean share = parent(path).isEmpty();
        return new Entry(path, name, node.content == null, node.content == null ? 0 : node.content.length,
                node.modified, share ? 8 * TIB : 0, share ? 3 * TIB : 0);
    }

    private String available(String folder, String name) throws Exception {
        requireFolder(folder);
        String path = folder + "/" + name;
        if (nodes.containsKey(path)) throw new IOException("目标位置已有同名项目");
        return path;
    }

    private void requireFolder(String folder) throws Exception {
        Node node = nodes.get(folder);
        if (node == null || node.content != null) throw new IOException("请选择有效目录");
    }

    private static boolean inside(String path, String directory) {
        return path.equals(directory) || path.startsWith(directory + "/");
    }

    static String parent(String path) {
        return path.substring(0, Math.max(0, path.lastIndexOf('/')));
    }
}
