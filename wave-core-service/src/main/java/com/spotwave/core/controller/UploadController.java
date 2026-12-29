package com.spotwave.core.controller;

import com.spotwave.common.enums.BaseCode;
import com.spotwave.common.exception.BaseException;
import com.spotwave.common.result.ApiResult;
import com.spotwave.core.context.UserHolder;
import com.spotwave.parameter.dto.UserDto;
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
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.LinkOption;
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
    private static final long MAX_IMAGE_BYTES = 10L * 1024L * 1024L;

    @Value("${spotwave.upload.base-dir:./uploads}")
    private String uploadBaseDir;

    @Value("${spotwave.upload.url-prefix:/uploads}")
    private String urlPrefix;

    @Operation(summary = "上传探店笔记图片")
    @PostMapping("/blog")
    public ApiResult<String> uploadBlogImage(@RequestParam("file") MultipartFile image) {
        Long userId = UserHolder.getUserId();
        if (userId == null || userId <= 0) {
            throw new BaseException(BaseCode.UNAUTHORIZED);
        }
        if (image == null || image.isEmpty()) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "上传文件不能为空");
        }
        if (image.getSize() > MAX_IMAGE_BYTES) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "单张图片不能超过 10MB");
        }
        String original = image.getOriginalFilename();
        String ext = extractExtension(original);
        if (!ALLOWED_EXT.contains(ext)) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "仅支持 jpg/jpeg/png/webp/gif 图片格式");
        }
        if (!matchesImageMagicBytes(image, ext)) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "文件内容与图片格式不匹配");
        }

        String uuid = UUID.randomUUID().toString().replace("-", "");
        String subDir = "blogs/" + userId;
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
        UserDto user = UserHolder.getUser();
        if (user == null || user.getId() == null || user.getId() <= 0) {
            throw new BaseException(BaseCode.UNAUTHORIZED);
        }
        if (relativePath == null || relativePath.isBlank() || relativePath.contains("..") || relativePath.contains("\\")) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "非法文件路径");
        }
        String cleaned = relativePath.startsWith(urlPrefix)
                ? relativePath.substring(urlPrefix.length())
                : relativePath;
        while (cleaned.startsWith("/")) {
            cleaned = cleaned.substring(1);
        }
        if (cleaned.isBlank()) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "非法文件路径");
        }
        boolean isAdmin = "ADMIN".equalsIgnoreCase(user.getRole());
        String ownerPrefix = "blogs/" + user.getId() + "/";
        if (!isAdmin && !cleaned.startsWith(ownerPrefix)) {
            throw new BaseException(BaseCode.FORBIDDEN, "无权删除他人上传的图片");
        }

        Path root = Paths.get(uploadBaseDir).toAbsolutePath().normalize();
        Path target = root.resolve(cleaned).normalize();
        if (target.equals(root) || !target.startsWith(root)) {
            throw new BaseException(BaseCode.PARAMETER_ERROR, "越界文件路径");
        }
        try {
            if (!Files.exists(target, LinkOption.NOFOLLOW_LINKS)) {
                return ApiResult.ok();
            }
            if (!Files.isRegularFile(target, LinkOption.NOFOLLOW_LINKS)) {
                throw new BaseException(BaseCode.PARAMETER_ERROR, "仅允许删除普通图片文件");
            }
            Path realRoot = root.toRealPath();
            Path realTarget = target.toRealPath();
            if (realTarget.equals(realRoot) || !realTarget.startsWith(realRoot)) {
                throw new BaseException(BaseCode.PARAMETER_ERROR, "越界文件路径");
            }
            Files.deleteIfExists(realTarget);
            return ApiResult.ok();
        } catch (BaseException ex) {
            throw ex;
        } catch (IOException ex) {
            log.warn("Failed to delete image {}: {}", target, ex.getMessage());
            throw new BaseException(BaseCode.FILE_UPLOAD_FAILED, "删除图片失败");
        }
    }

    public static boolean matchesImageMagicBytes(MultipartFile file, String ext) {
        try (InputStream in = file.getInputStream()) {
            byte[] header = new byte[12];
            int read = in.read(header);
            if (read < 4) {
                return false;
            }
            return switch (ext) {
                case "jpg", "jpeg" -> (header[0] & 0xFF) == 0xFF
                        && (header[1] & 0xFF) == 0xD8
                        && (header[2] & 0xFF) == 0xFF;
                case "png" -> (header[0] & 0xFF) == 0x89
                        && header[1] == 0x50 && header[2] == 0x4E && header[3] == 0x47;
                case "gif" -> header[0] == 'G' && header[1] == 'I' && header[2] == 'F' && header[3] == '8';
                case "webp" -> read >= 12
                        && header[0] == 'R' && header[1] == 'I' && header[2] == 'F' && header[3] == 'F'
                        && header[8] == 'W' && header[9] == 'E' && header[10] == 'B' && header[11] == 'P';
                default -> false;
            };
        } catch (IOException ex) {
            return false;
        }
    }

    private String extractExtension(String filename) {
        if (filename == null || !filename.contains(".")) {
            return "";
        }
        return filename.substring(filename.lastIndexOf('.') + 1).toLowerCase();
    }
}
