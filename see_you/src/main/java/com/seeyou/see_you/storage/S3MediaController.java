package com.seeyou.see_you.storage;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.MediaTypeFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.TimeUnit;

/**
 * S3 模式下从对象存储读取媒体文件，保持原来的 /banner/xxx.jpg 等 URL 不变。
 *
 * <p>对象不存在时回落到前端 dist 内置素材，保证默认头像 / 封面 / 背景仍然可用。
 */
@Slf4j
@RestController
@ConditionalOnProperty(name = "app.storage.backend", havingValue = "s3")
public class S3MediaController {

    private static final Set<String> MEDIA_DIRS = new HashSet<>(Arrays.asList(
            "banner", "cover", "avatar", "bg", "img", "diary", "user", "video", "audio"));

    private final FileStorageService storage;

    @Value("${web.dist-path:/app/web/dist}")
    private String distPath;

    public S3MediaController(FileStorageService storage) {
        this.storage = storage;
    }

    @GetMapping({
            "/banner/**", "/cover/**", "/avatar/**", "/bg/**", "/img/**",
            "/diary/**", "/user/**", "/video/**", "/audio/**"
    })
    public ResponseEntity<byte[]> serve(HttpServletRequest request) {
        String path = request.getRequestURI();
        if (path.startsWith("/")) path = path.substring(1);
        int slash = path.indexOf('/');
        if (slash <= 0) return ResponseEntity.notFound().build();

        String dir = path.substring(0, slash);
        String key = path.substring(slash + 1);
        if (!MEDIA_DIRS.contains(dir) || key.isBlank()) return ResponseEntity.notFound().build();

        byte[] bytes = null;
        try {
            bytes = storage.read(dir, key);
        } catch (Exception e) {
            // 对象存储里没有 → 尝试 dist 内置素材（单例时的默认头像/封面等）
            File builtIn = new File(distPath, dir + "/" + key);
            if (builtIn.isFile()) {
                try {
                    bytes = Files.readAllBytes(builtIn.toPath());
                } catch (Exception ignored) {
                    bytes = null;
                }
            }
        }
        if (bytes == null) return ResponseEntity.notFound().build();

        MediaType type = MediaTypeFactory.getMediaType(key).orElse(MediaType.APPLICATION_OCTET_STREAM);
        return ResponseEntity.ok()
                .contentType(type)
                .cacheControl(CacheControl.maxAge(7, TimeUnit.DAYS))
                .body(bytes);
    }
}
