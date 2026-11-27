package io.harbornas.mobile;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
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

    @Override public Device device() {
        return new Device("Home NAS", "DS923+", "7.2.2", "18天 6小时", 41, 8L * 1024 * 1024 * 1024);
    }

    @Override public Usage usage() {
        return new Usage(34, 2457600, 327680, 46, 3951369912L, 8L * 1024 * 1024 * 1024);
    }

    @Override public List<NetworkInterface> networkInterfaces() {
        return Collections.singletonList(new NetworkInterface("LAN 1",
                Collections.singletonList("192.0.2.24"), "已连接 · 2.5 Gbps · 网关 192.0.2.1"));
    }

    @Override public StorageSummary storage() {
        List<StorageVolume> volumes = Arrays.asList(
                new StorageVolume("存储卷 1", "正常", "Btrfs", 8 * TIB, 3 * TIB, true),
                new StorageVolume("存储卷 2", "正常", "ext4", 4 * TIB, 2200L * (1L << 30), true));
        List<DiskInfo> disks = Arrays.asList(
                new DiskInfo("硬盘 1", "ST8000VN004", "正常", 36, true),
                new DiskInfo("硬盘 2", "ST8000VN004", "正常", 37, true),
                new DiskInfo("硬盘 3", "WD40EFZX", "正常", 34, true));
        return new StorageSummary(volumes, disks);
    }

    @Override public boolean powerControlAvailable() { return true; }

    @Override public void powerControl(boolean reboot) throws Exception {
        throw new IOException("连接实际 NAS 后方可执行" + (reboot ? "重启" : "关机") + "操作");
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

    @Override public ContainerDetail containerDetail(Container container) {
        if ("jellyfin".equals(container.name)) {
            return new ContainerDetail(container.name, container.image, container.status, "host", "always",
                    "12天 4小时", "4.2%", "428 MiB / 4 GiB",
                    Collections.singletonList("8096 → 8096/tcp"),
                    Arrays.asList("/docker/jellyfin/config → /config (rw)", "/media → /media (ro)"),
                    Arrays.asList("TZ=Asia/Shanghai", "PUID=1026", "PGID=100"));
        }
        return new ContainerDetail(container.name, container.image, container.status, "bridge", "unless-stopped",
                container.running ? "6天 11小时" : "已停止", container.running ? "0.6%" : "0%",
                container.running ? "42 MiB / 1 GiB" : "0 B",
                "redis".equals(container.name) ? Collections.singletonList("6379 → 6379/tcp")
                        : Collections.singletonList("9443 → 9443/tcp"),
                Collections.singletonList("/docker/" + container.name + " → /data (rw)"),
                Collections.singletonList("TZ=Asia/Shanghai"));
    }

    @Override public void deleteContainer(Container container) throws Exception {
        if (container.running) throw new IOException("请先停止容器后再删除");
        services.remove(container.name);
    }

    @Override public List<String> images() {
        List<String> images = new ArrayList<>();
        for (Container container : services.values()) images.add(container.image);
        for (String extra : extraImages) if (!images.contains(extra)) images.add(extra);
        return images;
    }

    @Override public void pullImage(String repository, String tag) throws Exception {
        DsmNas.validImage(repository, tag);
        String image = repository + ":" + tag;
        if (!images().contains(image)) extraImages.add(image);
    }

    @Override public void deleteImage(String image) throws Exception {
        for (Container container : services.values()) {
            if (image.equals(container.image)) throw new IOException("镜像正在被容器 “" + container.name + "” 使用，无法删除");
        }
        if (!extraImages.remove(image)) throw new IOException("未找到该本地镜像");
    }

    @Override public List<Project> projects() {
        return Collections.singletonList(new Project("media-stack", "media-stack",
                projectRunning ? "运行中" : "已停止", projectRunning, true,
                "/docker/compose.yaml", Arrays.asList("jellyfin", "redis")));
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

    @Override public String logs(Container container, int limit) {
        String base = "08:30:10  " + container.name + " 载入配置文件\n"
                + "08:30:10  监听网络端口并初始化存储路径\n"
                + "08:30:11  服务初始化完成\n"
                + (container.running
                ? "08:30:12  健康检查通过 · 服务已就绪\n08:35:00  GET /health 200 OK (2ms)\n"
                : "09:19:45  收到停止信号 (SIGTERM)\n09:19:46  服务已停止\n");
        return limit > 160 ? "08:29:59  启动容器守护进程\n" + base : base;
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
