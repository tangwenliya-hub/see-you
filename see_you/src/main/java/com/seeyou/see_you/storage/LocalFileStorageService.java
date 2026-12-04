package com.seeyou.see_you.storage;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Set;

/** 本地磁盘实现：行为与原 UploadController 完全一致，作为默认后端 */
@Component
@ConditionalOnProperty(name = "app.storage.backend", havingValue = "local", matchIfMissing = true)
public class LocalFileStorageService implements FileStorageService {

    @Value("${upload.front-path:./upload}")
    private String rootPath;

    @Override
    public void store(String dir, String fileName, MultipartFile file) throws IOException {
        File root = new File(rootPath).getCanonicalFile();
        File dirFile = new File(root, dir).getCanonicalFile();
        if (!dirFile.getPath().startsWith(root.getPath() + File.separator)) {
            throw new IOException("非法的上传路径");
        }
        if (!dirFile.exists() && !dirFile.mkdirs()) {
            throw new IOException("上传目录创建失败，请检查 upload.front-path 配置");
        }
        file.transferTo(new File(dirFile, fileName));
    }

    @Override
    public List<FileInfo> list(String dir) {
        List<FileInfo> result = new ArrayList<>();
        File root = new File(rootPath, dir);
        if (!root.exists() || !root.isDirectory()) return result;

        collect(root, root, "", result);
        File[] subs = root.listFiles(File::isDirectory);
        if (subs != null) {
            Arrays.sort(subs, java.util.Comparator.comparing(File::getName));
            for (File sub : subs) collect(root, sub, sub.getName(), result);
        }
        result.sort((a, b) -> b.getTime().compareTo(a.getTime()));
        return result;
    }

    private void collect(File rootDir, File scanDir, String sub, List<FileInfo> result) {
        File[] files = scanDir.listFiles();
        if (files == null) return;
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        for (File f : files) {
            if (!f.isFile()) continue;
            String name = (sub.isEmpty() ? "" : sub + "/") + f.getName();
            result.add(new FileInfo(name,
                    "/" + rootDir.getName() + (sub.isEmpty() ? "" : "/" + sub) + "/" + f.getName(),
                    f.length(), fmt.format(new Date(f.lastModified()))));
        }
    }

    @Override
    public byte[] read(String dir, String objectKey) throws IOException {
        File root = new File(rootPath).getCanonicalFile();
        File file = new File(root, dir + "/" + objectKey).getCanonicalFile();
        if (!file.getPath().startsWith(root.getPath() + File.separator)) {
            throw new IOException("非法的文件路径");
        }
        return Files.readAllBytes(file.toPath());
    }
}
