package com.spotwave.core.controller;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.result.ApiResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Set;
import java.util.UUID;

@Slf4j
@Tag(name = "图片文件上传")
@RestController
@RequestMapping("/upload")
public class UploadController {

    private static final Set<String> ALLOWED_EXT = Set.of("jpg", "jpeg", "png", "webp", "gif");

    @Value("${spotwave.upload.base-dir:./uploads}")
    private String uploadBaseDir;

    @Value("${spotwave.upload.url-prefix:/uploads}")
    private String urlPrefix;

    @Operation(summary = "上传探店笔记图片")
    @PostMapping("/blog")
    public ApiResult<String> uploadBlogImage(@RequestParam("file") MultipartFile image) {
        if (image == null || image.isEmpty()) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "上传文件不能为空");
        }
        String original = image.getOriginalFilename();
        String ext = extractExtension(original);
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "仅支持 jpg/jpeg/png/webp/gif 图片格式");
        }

        String uuid = UUID.randomUUID().toString().replace("-", "");
        int hash = uuid.hashCode();
        String subDir = "blogs/" + (hash & 0xF) + "/" + ((hash >>> 4) & 0xF);
        String fileName = uuid + "." + ext;

        try {
            Path targetDir = Paths.get(uploadBaseDir, subDir).toAbsolutePath().normalize();
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(fileName);
            image.transferTo(targetFile.toFile());
            String publicUrl = urlPrefix + "/" + subDir + "/" + fileName;
            return ApiResult.ok(publicUrl);
        } catch (IOException ex) {
            log.error("Failed to store uploaded image", ex);
            throw new BaseException(BaseCode.FILE_UPLOAD_FAILED);
        }
    }

    @Operation(summary = "删除已上传的探店图片")
    @DeleteMapping("/blog/delete")
    public ApiResult<Void> deleteBlogImage(@RequestParam("name") String relativePath) {
        if (relativePath == null || relativePath.isBlank() || relativePath.contains("..")) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "非法文件路径");
        }
        String cleaned = relativePath.startsWith(urlPrefix)
                ? relativePath.substring(urlPrefix.length())
                : relativePath;
        if (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        Path root = Paths.get(uploadBaseDir).toAbsolutePath().normalize();
        Path target = root.resolve(cleaned).normalize();
        if (!target.startsWith(root)) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "越界文件路径");
        }
        try {
            Files.deleteIfExists(target);
            return ApiResult.ok();
        } catch (IOException ex) {
            log.warn("Failed to delete image {}: {}", target, ex.getMessage());
            throw new BaseException(BaseCode.FILE_UPLOAD_FAILED, "删除图片失败");
        }
    }

    private String extractExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase();
    }
}
