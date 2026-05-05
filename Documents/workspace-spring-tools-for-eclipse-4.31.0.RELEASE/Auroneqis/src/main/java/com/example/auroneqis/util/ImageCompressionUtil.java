package com.example.auroneqis.util;

import net.coobird.thumbnailator.Thumbnails;
import org.springframework.web.multipart.MultipartFile;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

public class ImageCompressionUtil {

    public static String compressImage(
            MultipartFile file,
            String uploadDir,
            String fileName
    ) throws IOException {

        Path uploadPath = Path.of(uploadDir);

        try {
            Files.createDirectories(uploadPath);  // safe to call even if already exists
        } catch (Exception e) {
            throw new IOException("Cannot create upload directory: " + uploadPath + " — " + e.getMessage(), e);
        }

        File outputFile = uploadPath.resolve(fileName).toFile();

        // STEP 1: Resize and convert to JPG
        Thumbnails.of(file.getInputStream())
                .size(800, 800)
                .outputFormat("jpg")
                .outputQuality(0.8f)
                .toFile(outputFile);

        // STEP 2: Compress until < 200KB using a temp file to avoid read/write conflict
        File tempFile = new File(outputFile.getParent(), "temp_" + fileName);
        long size = outputFile.length();
        float quality = 0.75f;

        while (size > 200 * 1024 && quality > 0.1f) {
            Thumbnails.of(outputFile)
                    .scale(1)
                    .outputFormat("jpg")
                    .outputQuality(quality)
                    .toFile(tempFile);                   // write to temp

            Files.move(tempFile.toPath(), outputFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING); // atomically replace

            size = outputFile.length();
            quality -= 0.05f;
        }

        if (tempFile.exists()) tempFile.delete();

        return fileName;
    }
}