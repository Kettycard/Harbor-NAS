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
        final String name, model, version;
        Device(String name, String model, String version) {
            this.name = name;
            this.model = model;
            this.version = version;
        }
    }

    final class Usage {
        final int cpuPercent;
        final long receiveBytesPerSecond, sendBytesPerSecond;

        Usage(int cpuPercent, long receiveBytesPerSecond, long sendBytesPerSecond) {
            this.cpuPercent = cpuPercent;
            this.receiveBytesPerSecond = receiveBytesPerSecond;
            this.sendBytesPerSecond = sendBytesPerSecond;
        }
    }

    final class NetworkInterface {
        final String name;
        final List<String> addresses;

        NetworkInterface(String name, List<String> addresses) {
            this.name = name;
            this.addresses = addresses;
        }
    }

    final class Project {
        final String id, name, status;
        final boolean running, controllable;
        Project(String id, String name, String status, boolean running, boolean controllable) {
            this.id = id;
            this.name = name;
            this.status = status;
            this.running = running;
            this.controllable = controllable;
        }
    }

    interface OpenOutput { OutputStream open() throws Exception; }
    interface Progress { void bytes(long count); }

    Device device() throws Exception;
    Usage usage() throws Exception;
    List<NetworkInterface> networkInterfaces() throws Exception;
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
    List<String> images() throws Exception;
    void pullImage(String repository, String tag) throws Exception;
    List<Project> projects() throws Exception;
    void controlProject(Project project, boolean start) throws Exception;
    void control(Container container, String action) throws Exception;
    String logs(Container container) throws Exception;
    void logout();
}
