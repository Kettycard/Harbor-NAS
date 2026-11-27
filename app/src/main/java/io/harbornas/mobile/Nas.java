package io.harbornas.mobile;

import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;

interface Nas {
    final class Entry {
        final String path, name;
        final boolean folder;
        final long size, modified, total, free;

        Entry(String path, String name, boolean folder, long size, long modified, long total, long free) {
            this.path = path;
            this.name = name;
            this.folder = folder;
            this.size = size;
            this.modified = modified;
            this.total = total;
            this.free = free;
        }
    }

    final class Page {
        final List<Entry> entries;
        final boolean more;
        Page(List<Entry> entries, boolean more) {
            this.entries = entries;
            this.more = more;
        }
    }

    final class Container {
        final String name, image, status;
        final boolean running, controllable;
        Container(String name, String image, String status, boolean running, boolean controllable) {
            this.name = name;
            this.image = image;
            this.status = status;
            this.running = running;
            this.controllable = controllable;
        }
    }

    final class Device {
        final String name, model, version, uptime;
        final int temperatureC;
        final long memoryTotalBytes;

        Device(String name, String model, String version) {
            this(name, model, version, "", -1, -1);
        }

        Device(String name, String model, String version, String uptime, int temperatureC, long memoryTotalBytes) {
            this.name = name;
            this.model = model;
            this.version = version;
            this.uptime = uptime;
            this.temperatureC = temperatureC;
            this.memoryTotalBytes = memoryTotalBytes;
        }
    }

    final class Usage {
        final int cpuPercent, memoryPercent;
        final long receiveBytesPerSecond, sendBytesPerSecond, memoryUsedBytes, memoryTotalBytes;

        Usage(int cpuPercent, long receiveBytesPerSecond, long sendBytesPerSecond) {
            this(cpuPercent, receiveBytesPerSecond, sendBytesPerSecond, -1, -1, -1);
        }

        Usage(int cpuPercent, long receiveBytesPerSecond, long sendBytesPerSecond,
              int memoryPercent, long memoryUsedBytes, long memoryTotalBytes) {
            this.cpuPercent = cpuPercent;
            this.receiveBytesPerSecond = receiveBytesPerSecond;
            this.sendBytesPerSecond = sendBytesPerSecond;
            this.memoryPercent = memoryPercent;
            this.memoryUsedBytes = memoryUsedBytes;
            this.memoryTotalBytes = memoryTotalBytes;
        }
    }

    final class NetworkInterface {
        final String name, details;
        final List<String> addresses;

        NetworkInterface(String name, List<String> addresses) {
            this(name, addresses, "");
        }

        NetworkInterface(String name, List<String> addresses, String details) {
            this.name = name;
            this.addresses = addresses;
            this.details = details;
        }
    }

    final class StorageVolume {
        final String name, status, fileSystem;
        final long totalBytes, freeBytes;
        final boolean healthy;

        StorageVolume(String name, String status, String fileSystem, long totalBytes, long freeBytes, boolean healthy) {
            this.name = name;
            this.status = status;
            this.fileSystem = fileSystem;
            this.totalBytes = totalBytes;
            this.freeBytes = freeBytes;
            this.healthy = healthy;
        }
    }

    final class DiskInfo {
        final String name, model, status;
        final int temperatureC;
        final boolean healthy;

        DiskInfo(String name, String model, String status, int temperatureC, boolean healthy) {
            this.name = name;
            this.model = model;
            this.status = status;
            this.temperatureC = temperatureC;
            this.healthy = healthy;
        }
    }

    final class StorageSummary {
        final List<StorageVolume> volumes;
        final List<DiskInfo> disks;

        StorageSummary(List<StorageVolume> volumes, List<DiskInfo> disks) {
            this.volumes = volumes;
            this.disks = disks;
        }
    }

    final class ContainerDetail {
        final String name, image, status, networkMode, restartPolicy, uptime, cpuUsage, memoryUsage;
        final List<String> ports, mounts, env;

        ContainerDetail(String name, String image, String status, String networkMode, String restartPolicy,
                        String uptime, String cpuUsage, String memoryUsage,
                        List<String> ports, List<String> mounts, List<String> env) {
            this.name = name;
            this.image = image;
            this.status = status;
            this.networkMode = networkMode;
            this.restartPolicy = restartPolicy;
            this.uptime = uptime;
            this.cpuUsage = cpuUsage;
            this.memoryUsage = memoryUsage;
            this.ports = ports;
            this.mounts = mounts;
            this.env = env;
        }
    }

    final class Project {
        final String id, name, status, path;
        final boolean running, controllable;
        final List<String> services;

        Project(String id, String name, String status, boolean running, boolean controllable) {
            this(id, name, status, running, controllable, "", java.util.Collections.emptyList());
        }

        Project(String id, String name, String status, boolean running, boolean controllable,
                String path, List<String> services) {
            this.id = id;
            this.name = name;
            this.status = status;
            this.running = running;
            this.controllable = controllable;
            this.path = path;
            this.services = services;
        }
    }

    interface OpenOutput { OutputStream open() throws Exception; }
    interface Progress { void bytes(long count); }

    Device device() throws Exception;
    Usage usage() throws Exception;
    List<NetworkInterface> networkInterfaces() throws Exception;
    StorageSummary storage() throws Exception;
    boolean powerControlAvailable();
    void powerControl(boolean reboot) throws Exception;
    Page files(String folder, int offset, String sort, boolean descending) throws Exception;
    Page search(String folder, String pattern) throws Exception;
    void mkdir(String folder, String name) throws Exception;
    void rename(Entry entry, String name) throws Exception;
    void delete(Entry entry) throws Exception;
    void copyMove(Entry entry, String destination, boolean move) throws Exception;
    String share(Entry entry, String password, String expiry) throws Exception;
    void upload(String folder, String name, InputStream input, long size, Progress progress) throws Exception;
    void download(Entry entry, OpenOutput output, long max, Progress progress) throws Exception;
    boolean dockerAvailable();
    boolean dockerImagesAvailable();
    boolean dockerProjectsAvailable();
    List<Container> containers() throws Exception;
    ContainerDetail containerDetail(Container container) throws Exception;
    void deleteContainer(Container container) throws Exception;
    List<String> images() throws Exception;
    void pullImage(String repository, String tag) throws Exception;
    void deleteImage(String image) throws Exception;
    List<Project> projects() throws Exception;
    void controlProject(Project project, boolean start) throws Exception;
    void control(Container container, String action) throws Exception;
    String logs(Container container, int limit) throws Exception;
    default String logs(Container container) throws Exception { return logs(container, 160); }
    void logout();
}
