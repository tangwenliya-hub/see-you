package com.seeyou.see_you.storage;

/** 上传目录下的一个文件（前端弹窗网格展示用） */
public class FileInfo {

    private final String name;
    private final String url;
    private final long size;
    private final String time;

    public FileInfo(String name, String url, long size, String time) {
        this.name = name;
        this.url = url;
        this.size = size;
        this.time = time;
    }

    public String getName() {
        return name;
    }

    public String getUrl() {
        return url;
    }

    public long getSize() {
        return size;
    }

    public String getTime() {
        return time;
    }
}
