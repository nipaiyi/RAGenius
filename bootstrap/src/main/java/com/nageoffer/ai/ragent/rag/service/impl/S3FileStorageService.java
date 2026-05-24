/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License.  You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.nageoffer.ai.ragent.rag.service.impl;

import cn.hutool.core.lang.Assert;
import com.nageoffer.ai.ragent.rag.dto.StoredFileDTO;
import com.nageoffer.ai.ragent.rag.service.FileStorageService;
import com.nageoffer.ai.ragent.rag.util.FileTypeDetector;
import lombok.RequiredArgsConstructor;
import lombok.SneakyThrows;
import org.apache.tika.Tika;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class S3FileStorageService implements FileStorageService {

    private final S3Client s3Client;
    private final S3Presigner s3Presigner;

    private static final Tika TIKA = new Tika();
    private static final Duration PRESIGN_DURATION = Duration.ofMinutes(10);
    private static final int CONNECT_TIMEOUT_MS = 10_000;
    private static final int READ_TIMEOUT_MS = 60_000;

    @Override
    @SneakyThrows
    public StoredFileDTO upload(String bucketName, MultipartFile file) {
        // ========== 步骤 1：基础校验 ==========
        // 验证 bucket 名称是否为空
        validateBucketName(bucketName);
        Assert.isFalse(file == null || file.isEmpty(), "上传文件不能为空");

        // ========== 步骤 2：获取文件元信息 ==========
        // 获取文件名
        String originalFilename = file.getOriginalFilename();
        long size = file.getSize();

        // ========== 步骤 3：真实文件类型检测（防止后缀篡改）==========
        // TIKA 只读流的前几 KB 来探测类型，不会加载整个文件  通过前几比特数据 检测文件类型是否与后缀相符 因为可能修改后缀来传输 这样就可能有问题
        // 判断真实的mime类型
        String detectedContentType;
        try (InputStream is = file.getInputStream()) {
            // Tika 只读取前几 KB 来探测类型，不会加载整个文件
            detectedContentType = TIKA.detect(is, originalFilename);
        }

        // ========== 步骤 4：流式上传到 S3 ==========
        // MultipartFile.getInputStream() 每次调用都返回新流（从底层临时文件重新打开），无需再创建临时文件
        try (InputStream is = file.getInputStream()) {
            return streamUploadToS3(bucketName, is, size, originalFilename, detectedContentType);
        }
    }

    /**
     * 这是url 上传文件
     * 通过 MultipartFile 上传文件
     */
    @Override
    @SneakyThrows
    public StoredFileDTO upload(String bucketName, InputStream content, long size, String originalFilename, String contentType) {
        validateBucketName(bucketName);
        Assert.notNull(content, "上传内容不能为空");
        Assert.isTrue(size >= 0, "上传内容大小不能小于 0");
        String detected = resolveContentType(originalFilename, contentType);
        return streamUploadToS3(bucketName, content, size, originalFilename, detected);
    }

    @Override
    @SneakyThrows
    public StoredFileDTO upload(String bucketName, byte[] content, String originalFilename, String contentType) {
        validateBucketName(bucketName);
        Assert.notNull(content, "上传内容不能为空");
        String detected = resolveContentType(originalFilename, contentType);
        // byte[] 本身已在内存中，ByteArrayInputStream 不产生额外拷贝
        return streamUploadToS3(bucketName, new ByteArrayInputStream(content), content.length, originalFilename, detected);
    }

    @Override
    public InputStream openStream(String url) {
        S3Location loc = parseS3Url(url);
        return s3Client.getObject(b -> b.bucket(loc.bucket()).key(loc.key()));
    }

    @Override
    @SneakyThrows
    public void deleteByUrl(String url) {
        S3Location loc = parseS3Url(url);
        s3Client.deleteObject(b -> b.bucket(loc.bucket()).key(loc.key()));
    }

    /**
     * 通过 S3Presigner 生成预签名 URL，配合 HttpURLConnection 流式上传
     * <p>
     * 为什么不用 SDK 的 putObject / S3TransferManager？
     * AWS SDK v2 (截至 2.40.x) 的所有同步/异步上传 API 都会在 SigV4 签名管线中
     * 将 payload 缓冲到堆内存（即使使用 RequestBody.fromFile）
     * <p>
     * 预签名 URL 将鉴权信息编码到 URL 查询参数中，payload 使用 UNSIGNED-PAYLOAD，
     * 不需要预读内容计算 SHA-256。HttpURLConnection.setFixedLengthStreamingMode
     * 保证请求体流式发送，全程堆内存占用仅为内部 buffer 大小
     */
    @SneakyThrows
    private StoredFileDTO streamUploadToS3(String bucketName, InputStream inputStream,
                                           long size, String originalFilename,
                                           String detectedContentType)
    {
        // 生成 S3 Key
        String s3Key = generateS3Key(originalFilename);

        // 1. 生成预签名 URL（纯 CPU 计算，无 IO） 如果使用传统方法会把整个文件都加载到内存 生成预签名 URL（只是计算签名，不上传内容）
        PresignedPutObjectRequest presignedReq = s3Presigner.presignPutObject(p -> p
                .signatureDuration(PRESIGN_DURATION) // 10 分钟有效期
                .putObjectRequest(PutObjectRequest.builder()
                        .bucket(bucketName)
                        .key(s3Key)
                        .contentType(detectedContentType)
                        .build()));

        // 2. 流式上传 （只使用很小的缓冲区）
        streamPutViaPresignedUrl(presignedReq, inputStream, size, detectedContentType);

        // 3. 构建返回结果
        String url = toS3Url(bucketName, s3Key);
        return buildStoredFileDTO(url, originalFilename, detectedContentType, size);
    }

    @Override
    @SneakyThrows
    public StoredFileDTO reliableUpload(String bucketName, InputStream content, long size,
                                        String originalFilename, String contentType) {
        validateBucketName(bucketName);
        Assert.notNull(content, "上传内容不能为空");
        Assert.isTrue(size >= 0, "上传内容大小不能小于 0");
        String detected = resolveContentType(originalFilename, contentType);

        String s3Key = generateS3Key(originalFilename);

        s3Client.putObject(
                PutObjectRequest.builder()
                        .bucket(bucketName)
                        .key(s3Key)
                        .contentType(detected)
                        .build(),
                RequestBody.fromInputStream(content, size));

        String url = toS3Url(bucketName, s3Key);
        return buildStoredFileDTO(url, originalFilename, detected, size);
    }

    /**
     * 使用预签名 URL 执行 HTTP PUT 流式上传
     * @param presignedReq 预签名请求
     * @param inputStream 输入流
     * @param size 文件大小
     * @param contentType 文件类型
     */
    private void streamPutViaPresignedUrl(PresignedPutObjectRequest presignedReq,
                                          InputStream inputStream,
                                          long size,
                                          String contentType) throws IOException
    {
        // 创建 HTTP 连接 为何没使用 OkHttpClient  因为 HttpURLConnection 默认使用 chunked 编码
        HttpURLConnection conn = (HttpURLConnection) presignedReq.url().openConnection();
        try {
            //设置请求参数
            conn.setDoOutput(true);
            conn.setRequestMethod("PUT");
            conn.setFixedLengthStreamingMode(size);
            conn.setConnectTimeout(CONNECT_TIMEOUT_MS);
            conn.setReadTimeout(READ_TIMEOUT_MS);

            //这行是把“签名时承诺的请求头”同步到真实请求，保证 S3 验签通过。
            presignedReq.signedHeaders()
                    .forEach((k, vs) -> vs.forEach(v -> conn.addRequestProperty(k, v)));

            if (contentType != null && !contentType.isBlank()) {
                conn.setRequestProperty("Content-Type", contentType);
            }
            try (OutputStream out = conn.getOutputStream()) {
                inputStream.transferTo(out); //流式写入（transferTo 使用内部缓冲区，不会一次性加载）
            }

            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                String errorBody = readErrorStream(conn);
                throw new IOException(String.format(
                        "S3 流式上传失败: HTTP %d, url=%s, body=%s",
                        code, presignedReq.url(), errorBody));
            }
        } finally {
            //确保连接释放
            conn.disconnect();
        }
    }

    private String readErrorStream(HttpURLConnection conn) {
        try (InputStream err = conn.getErrorStream()) {
            return err != null ? new String(err.readAllBytes(), StandardCharsets.UTF_8) : "(empty)";
        } catch (IOException e) {
            return "(read error: " + e.getMessage() + ")";
        }
    }

    private String toS3Url(String bucket, String key) {
        return "s3://" + bucket + "/" + key;
    }

    private S3Location parseS3Url(String url) {
        URI uri = URI.create(url);
        if (!"s3".equalsIgnoreCase(uri.getScheme())) {
            throw new IllegalArgumentException("Unsupported url scheme: " + url);
        }
        String bucket = uri.getHost();
        String path = uri.getPath();
        if (bucket == null || bucket.isBlank()) {
            throw new IllegalArgumentException("Invalid s3 url (bucket missing): " + url);
        }
        String key = (path != null && path.startsWith("/")) ? path.substring(1) : path;
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("Invalid s3 url (key missing): " + url);
        }
        return new S3Location(bucket, key);
    }

    private record S3Location(String bucket, String key) {
    }

    /**
     * 提取文件后缀
     */
    private String extractSuffix(String filename) {
        if (filename == null) return "";
        int idx = filename.lastIndexOf('.');
        return (idx < 0 || idx == filename.length() - 1) ? "" : filename.substring(idx + 1).trim();
    }

    /**
     * 生成 S3 Key
     */
    private String generateS3Key(String originalFilename) {
        // 获得文件后缀
        String suffix = extractSuffix(originalFilename);
        UUID uuid = UUID.randomUUID();
        // 把 UUID 的 128 位转换成 32 位十六进制字符串 去掉标准格式的连字符，更简洁   因为你看550e8400-e29b-41d4-a716-446655440000（36字符）
        // 这种就是标准的uuid 不简洁  550e8400e29b41d4a716446655440000 这是去掉后
        String key = String.format("%016x%016x", uuid.getMostSignificantBits(), uuid.getLeastSignificantBits());
        return suffix.isBlank() ? key : key + "." + suffix;
    }

    /**
     * 校验 bucketName 是否符合 S3 命名规范。
     * <p>
     * S3 bucket 命名规则（同时兼容 Milvus Collection 命名）:
     * - 只能包含小写字母、数字和连字符（-）
     * - 不能包含下划线（_）或大写字母
     * - 必须以小写字母或数字开头和结尾
     * - 长度在 3-63 之间
     * - 不能是 IP 地址格式
     */
    private void validateBucketName(String bucketName) {
        Assert.notBlank(bucketName, "bucketName 不能为空");
        Assert.isTrue(bucketName.length() >= 3 && bucketName.length() <= 63,
                "bucketName 长度必须在 3-63 之间，当前: " + bucketName.length());
        Assert.isTrue(bucketName.matches("^[a-z0-9][a-z0-9\\-]*[a-z0-9]$|^[a-z0-9]$"),
                "bucketName 只能包含小写字母、数字和连字符（-），且必须以字母或数字开头和结尾，当前: " + bucketName);
        Assert.isTrue(!bucketName.matches("^\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}$"),
                "bucketName 不能是 IP 地址格式，当前: " + bucketName);
        Assert.isTrue(!bucketName.contains("--"),
                "bucketName 不能包含连续连字符（--），当前: " + bucketName);
    }

    /**
     * 构建 StoredFileDTO
     */
    private StoredFileDTO buildStoredFileDTO(String url, String originalFilename,
                                             String contentType, long size) {
        String detectedType = FileTypeDetector.detectType(originalFilename, contentType);
        return StoredFileDTO.builder()
                .url(url)
                .detectedType(detectedType)
                .size(size)
                .originalFilename(originalFilename)
                .build();
    }

    private String resolveContentType(String originalFilename, String contentType) {
        if (contentType != null && !contentType.isBlank()) return contentType;
        if (originalFilename != null && !originalFilename.isBlank()) return TIKA.detect(originalFilename);
        return null;
    }
}
