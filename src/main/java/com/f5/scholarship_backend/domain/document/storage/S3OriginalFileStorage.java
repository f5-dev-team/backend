package com.f5.scholarship_backend.domain.document.storage;

import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Map;
import java.util.Objects;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import com.f5.scholarship_backend.domain.document.client.DocumentException;
import com.f5.scholarship_backend.domain.document.config.FileProperties;
import com.f5.scholarship_backend.domain.document.enums.OriginalFileType;

public class S3OriginalFileStorage implements OriginalFileStorage {
    private final S3Client client;
    private final FileProperties properties;
    public S3OriginalFileStorage(S3Client client, FileProperties properties) { this.client = client; this.properties = properties; }
    @Override
    public Location store(String key, byte[] bytes, String sha256, OriginalFileType type) {
        try {
            if (Thread.currentThread().isInterrupted()) { throw DocumentException.storage(); }
            String checksum = Base64.getEncoder().encodeToString(HexFormat.of().parseHex(sha256));
            try {
                var response = client.putObject(PutObjectRequest.builder().bucket(properties.bucket()).key(key)
                        .ifNoneMatch("*").contentType(type.contentType()).contentLength((long) bytes.length)
                        .checksumSHA256(checksum).metadata(Map.of("sha256", sha256)).build(), RequestBody.fromBytes(bytes));
                return new Location(properties.bucket(), key, response.versionId());
            } catch (S3Exception conflict) {
                if (conflict.statusCode() != 412) { throw conflict; }
                var existing = client.headObject(HeadObjectRequest.builder().bucket(properties.bucket()).key(key)
                        .checksumMode(ChecksumMode.ENABLED).build());
                if (!Objects.equals(existing.contentLength(), (long) bytes.length)) {
                    throw DocumentException.storage();
                }
                if (existing.checksumSHA256() == null) {
                    verifyExistingContent(key, existing, bytes.length, checksum);
                } else if (!checksum.equals(existing.checksumSHA256())) {
                    throw DocumentException.storage();
                }
                return new Location(properties.bucket(), key, existing.versionId());
            }
        } catch (IOException | NoSuchAlgorithmException | RuntimeException failure) {
            throw DocumentException.storage();
        }
    }

    private void verifyExistingContent(String key, HeadObjectResponse existing, int size, String checksum)
            throws IOException, NoSuchAlgorithmException {
        var request = GetObjectRequest.builder().bucket(properties.bucket()).key(key);
        String versionId = existing.versionId();
        if (versionId != null && !versionId.isBlank() && !"null".equals(versionId)) {
            request.versionId(versionId);
        } else {
            // The ETag binds the read to the object observed by HEAD when S3 has no immutable version ID.
            String eTag = existing.eTag();
            if (eTag == null || eTag.isBlank()) {
                throw DocumentException.storage();
            }
            request.ifMatch(eTag);
        }

        var digest = MessageDigest.getInstance("SHA-256");
        try (var body = client.getObject(request.build())) {
            try {
                if (!Objects.equals(body.response().contentLength(), (long) size)) {
                    throw DocumentException.storage();
                }
                byte[] buffer = new byte[8192];
                int remaining = size;
                while (remaining > 0) {
                    if (Thread.currentThread().isInterrupted()) {
                        throw DocumentException.storage();
                    }
                    int count = body.read(buffer, 0, Math.min(buffer.length, remaining));
                    if (count < 0) {
                        throw DocumentException.storage();
                    }
                    digest.update(buffer, 0, count);
                    remaining -= count;
                }
                if (Thread.currentThread().isInterrupted() || body.read() != -1
                        || !checksum.equals(Base64.getEncoder().encodeToString(digest.digest()))) {
                    throw DocumentException.storage();
                }
            } catch (IOException | RuntimeException failure) {
                body.abort();
                throw failure;
            }
        }
    }
}
