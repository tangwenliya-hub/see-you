package com.seeyou.see_you.controller;

import com.seeyou.see_you.storage.FileInfo;
import com.seeyou.see_you.storage.FileStorageService;
import com.seeyou.see_you.util.BizException;
import com.seeyou.see_you.util.Result;
import jakarta.annotation.Resource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.*;

/**
 * 文件上传
 *
 * <p>安全约定（防止任意文件写入 / 路径穿越）：
 * <ol>
 *   <li>dir 只能取白名单内的值，杜绝 {@code dir=../../} 写到任意目录；</li>
 *   <li>扩展名按目录类型白名单校验，禁止上传 .jsp/.exe/.html 等可执行内容；</li>
 *   <li>单文件大小按类型限制，超出直接拒绝；</li>
 *   <li>实际落盘由 FileStorageService 负责：local 模式做 canonical path 复核，s3 模式按 key 隔离。</li>
 * </ol>
 *
 * <p>多实例部署时把 STORAGE_BACKEND 设为 s3，上传文件写入对象存储，
 * 其他实例通过 S3MediaController 用同样的 /banner/xxx.jpg URL 读取。
 */
@Slf4j
@RestController
@RequestMapping("/upload")
public class UploadController {

    @Resource
    private FileStorageService storage;

    /** 允许上传的目录 -> 允许的扩展名 */
    private static final Map<String, Set<String>> ALLOWED_DIRS = new HashMap<>();

    /** 各目录单文件大小上限（字节） */
    private static final Map<String, Long> MAX_SIZE = new HashMap<>();

    static {
        Set<String> img = new HashSet<>(Arrays.asList(".jpg", ".jpeg", ".png", ".gif", ".webp", ".bmp"));
        Set<String> video = new HashSet<>(Arrays.asList(".mp4", ".webm", ".mov", ".avi", ".mkv", ".flv", ".wmv", ".m4v"));
        Set<String> audio = new HashSet<>(Arrays.asList(".mp3", ".wav", ".ogg", ".m4a", ".flac", ".aac", ".wma"));

        ALLOWED_DIRS.put("banner", img);
        ALLOWED_DIRS.put("cover", img);
        ALLOWED_DIRS.put("avatar", img);
        ALLOWED_DIRS.put("bg", img);
        ALLOWED_DIRS.put("img", img);
        ALLOWED_DIRS.put("diary", img);
        ALLOWED_DIRS.put("user", img);
        ALLOWED_DIRS.put("video", video);
        ALLOWED_DIRS.put("audio", audio);

        MAX_SIZE.put("video", 200L * 1024 * 1024);   // 视频 200MB
        MAX_SIZE.put("audio", 50L * 1024 * 1024);    // 音频 50MB
    }

    private static final long DEFAULT_MAX_SIZE = 5L * 1024 * 1024;

    private static Set<String> extOf(String dir) {
        return ALLOWED_DIRS.getOrDefault(dir, ALLOWED_DIRS.get("banner"));
    }

    @PostMapping("/file")
    public Result<Map<String, String>> upload(
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "dir", defaultValue = "banner") String dir) {

        if (file.isEmpty()) throw new BizException("文件不能为空");

        // 1) 目录白名单（同时挡掉 ../ 这类路径穿越写法）
        String safeDir = dir == null ? "banner" : dir.toLowerCase(Locale.ROOT).trim();
        Set<String> allowExt = ALLOWED_DIRS.get(safeDir);
        if (allowExt == null) {
            throw new BizException("不支持的上传目录：" + dir);
        }

        // 2) 扩展名白名单
        String original = file.getOriginalFilename();
        String ext = "";
        if (original != null && original.contains(".")) {
            ext = original.substring(original.lastIndexOf(".")).toLowerCase(Locale.ROOT);
        }
        if (ext.isEmpty() || !allowExt.contains(ext)) {
            throw new BizException("不支持的文件类型" + ext + "，仅允许：" + String.join("/", allowExt));
        }

        // 3) 大小限制
        long max = MAX_SIZE.getOrDefault(safeDir, DEFAULT_MAX_SIZE);
        if (file.getSize() > max) {
            throw new BizException("文件超过大小限制（最大 " + (max / 1024 / 1024) + "MB）");
        }

        try {
            // 4) 随机文件名，避免覆盖与猜测；URL 保持原来的 /{dir}/{name}
            String newName = UUID.randomUUID().toString().replace("-", "") + ext;
            storage.store(safeDir, newName, file);

            Map<String, String> data = new HashMap<>();
            data.put("url", "/" + safeDir + "/" + newName);
            data.put("name", newName);
            return Result.success(data);
        } catch (Exception e) {
            // 不回传 e.getMessage()：可能包含服务器绝对路径或存储内网地址
            log.error("文件上传失败，dir={}", safeDir, e);
            throw new BizException("上传失败，请稍后重试");
        }
    }

    /** 列出目录里的已有文件，供前端弹窗展示缩略图网格 */
    @GetMapping("/list")
    public Result<List<Map<String, String>>> listFiles(
            @RequestParam(value = "dir", defaultValue = "banner") String dir) {

        String safeDir = dir == null ? "banner" : dir.toLowerCase(Locale.ROOT).trim();
        if (!ALLOWED_DIRS.containsKey(safeDir)) {
            throw new BizException("不支持的目录：" + dir);
        }

        Set<String> finalAllow = extOf(safeDir);
        List<Map<String, String>> result = new ArrayList<>();
        for (FileInfo item : storage.list(safeDir)) {
            String lower = item.getName().toLowerCase(Locale.ROOT);
            if (finalAllow.stream().noneMatch(lower::endsWith)) continue;

            Map<String, String> map = new HashMap<>();
            map.put("name", item.getName());
            map.put("url", item.getUrl());
            map.put("size", item.getSize() + "");
            map.put("time", item.getTime());
            result.add(map);
        }
        return Result.success(result);
    }
}
