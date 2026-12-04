package com.seeyou.see_you.storage;

import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;

/**
 * 上传文件存储抽象。
 *
 * <p>local：写本地目录，配合持久化卷使用（单机）。
 * s3：写对象存储，多实例共享，任意一个实例上传的文件其他实例都能读到。
 */
public interface FileStorageService {

    /** 保存文件；fileName 由调用方生成（UUID + 扩展名） */
    void store(String dir, String fileName, MultipartFile file) throws IOException;

    /** 列出目录（含一级子目录）里的文件 */
    List<FileInfo> list(String dir);

    /** 读取文件字节；objectKey 是相对 dir 的路径，可含子目录 */
    byte[] read(String dir, String objectKey) throws IOException;
}
