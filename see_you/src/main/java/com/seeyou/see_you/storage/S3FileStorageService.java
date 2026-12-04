package com.seeyou.see_you.storage;

import jakarta.annotation.PostConstruct;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.ResponseBytes;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectResponse;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Request;
import software.amazon.awssdk.services.s3.model.ListObjectsV2Response;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Object;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/** S3 兼容对象存储实现：多实例共享上传文件 */
@Slf4j
@Component
@ConditionalOnProperty(name = "app.storage.backend", havingValue = "s3")
public class S3FileStorageService implements FileStorageService {

    private final S3Client s3Client;

    @Value("${app.storage.s3.bucket:}")
    private String bucket;

    public S3FileStorageService(S3Client s3Client) {
        this.s3Client = s3Client;
    }

    @PostConstruct
    public void checkConfig() {
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalStateException("STORAGE_BACKEND=s3 时必须配置 S3_BUCKET");
        }
        log.info("[文件存储] 使用 S3 兼容后端, bucket={}", bucket);
    }

    @Override
    public void store(String dir, String fileName, MultipartFile file) throws IOException {
        String key = dir + "/" + fileName;
        // 流式上传，避免 200MB 视频整个读进堆内存
        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(bucket)
                        .key(key)
                        .contentType(file.getContentType())
                        .build(),
                RequestBody.fromInputStream(file.getInputStream(), file.getSize()));
    }

    @Override
    public List<FileInfo> list(String dir) {
        String prefix = dir + "/";
        List<FileInfo> result = new ArrayList<>();
        ListObjectsV2Response response = s3Client.listObjectsV2(
                ListObjectsV2Request.builder().bucket(bucket).prefix(prefix).build());
        SimpleDateFormat fmt = new SimpleDateFormat("yyyy-MM-dd HH:mm");
        for (S3Object obj : response.contents()) {
            String key = obj.key();
            if (key.endsWith("/") || key.equals(prefix)) continue;
            String name = key.substring(prefix.length());
            result.add(new FileInfo(name, "/" + key, obj.size(),
                    fmt.format(Date.from(obj.lastModified()))));
        }
        result.sort((a, b) -> b.getTime().compareTo(a.getTime()));
        return result;
    }

    @Override
    public byte[] read(String dir, String objectKey) throws IOException {
        String key = dir + "/" + objectKey;
        ResponseBytes<GetObjectResponse> object = s3Client.getObjectAsBytes(
                GetObjectRequest.builder().bucket(bucket).key(key).build());
        return object.asByteArray();
    }
}
