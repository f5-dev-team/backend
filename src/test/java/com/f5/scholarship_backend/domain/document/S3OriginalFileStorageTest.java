package com.f5.scholarship_backend.domain.document;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import com.f5.scholarship_backend.domain.document.client.DocumentException;
import com.f5.scholarship_backend.domain.document.enums.OriginalFileType;
import com.f5.scholarship_backend.domain.document.storage.S3OriginalFileStorage;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import software.amazon.awssdk.core.ResponseInputStream;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.any;

class S3OriginalFileStorageTest {
    private final S3Client client = mock(S3Client.class);
    private final byte[] bytes = "%PDF-1.7 합성".getBytes(StandardCharsets.UTF_8);
    private String hash() throws Exception { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
    @Test void uploadsWithPreconditionAndChecksumWithoutPublicAcl() throws Exception {
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenReturn(PutObjectResponse.builder().versionId("v1").build());
        var result = new S3OriginalFileStorage(client, FileValidatorTest.properties()).store("path/a.pdf", bytes, hash(), OriginalFileType.PDF);
        var request = ArgumentCaptor.forClass(PutObjectRequest.class);
        verify(client).putObject(request.capture(), any(RequestBody.class));
        assertThat(request.getValue().ifNoneMatch()).isEqualTo("*");
        assertThat(request.getValue().checksumSHA256()).isEqualTo(Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes)));
        assertThat(request.getValue().acl()).isNull();
        assertThat(result.versionId()).isEqualTo("v1");
    }
    @Test void reusesOnlyVerifiedExistingObject() throws Exception {
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class))).thenThrow(S3Exception.builder().statusCode(412).build());
        String checksum = Base64.getEncoder().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes));
        when(client.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder()
                .contentLength((long) bytes.length).checksumSHA256(checksum).versionId("old").build());
        var storage = new S3OriginalFileStorage(client, FileValidatorTest.properties());
        assertThat(storage.store("path/a.pdf", bytes, hash(), OriginalFileType.PDF).versionId()).isEqualTo("old");
        when(client.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder()
                .contentLength((long) bytes.length).checksumSHA256("wrong").build());
        assertThatThrownBy(() -> storage.store("path/a.pdf", bytes, hash(), OriginalFileType.PDF)).isInstanceOf(DocumentException.class);
        verify(client, never()).getObject(any(GetObjectRequest.class));
        verify(client, never()).deleteObject(any(DeleteObjectRequest.class));
    }
    @Test void reusesChecksumlessObjectAfterVerifyingExactVersionBytes() throws Exception {
        existingWithoutChecksum("legacy-version", null);
        when(client.getObject(any(GetObjectRequest.class))).thenReturn(response(bytes));

        var result = new S3OriginalFileStorage(client, FileValidatorTest.properties())
                .store("path/a.pdf", bytes, hash(), OriginalFileType.PDF);

        assertThat(result.versionId()).isEqualTo("legacy-version");
        var request = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(client).getObject(request.capture());
        assertThat(request.getValue().versionId()).isEqualTo("legacy-version");
        assertThat(request.getValue().key()).isEqualTo("path/a.pdf");
        verify(client, times(1)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
        verify(client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test void unversionedObjectReadRequiresTheObservedETag() throws Exception {
        existingWithoutChecksum(null, "\"legacy-etag\"");
        when(client.getObject(any(GetObjectRequest.class))).thenReturn(response(bytes));

        new S3OriginalFileStorage(client, FileValidatorTest.properties())
                .store("path/a.pdf", bytes, hash(), OriginalFileType.PDF);

        var request = ArgumentCaptor.forClass(GetObjectRequest.class);
        verify(client).getObject(request.capture());
        assertThat(request.getValue().ifMatch()).isEqualTo("\"legacy-etag\"");
        assertThat(request.getValue().versionId()).isNull();
    }

    @Test void rejectsChecksumlessObjectWithDifferentOrIncompleteBytes() throws Exception {
        existingWithoutChecksum("legacy-version", null);
        byte[] changed = bytes.clone();
        changed[0] ^= 1;
        var storage = new S3OriginalFileStorage(client, FileValidatorTest.properties());

        for (byte[] content : List.of(changed, Arrays.copyOf(bytes, bytes.length + 1),
                Arrays.copyOf(bytes, bytes.length - 1))) {
            when(client.getObject(any(GetObjectRequest.class))).thenReturn(response(content));
            assertThatThrownBy(() -> storage.store("path/a.pdf", bytes, hash(), OriginalFileType.PDF))
                    .isInstanceOf(DocumentException.class);
        }
        verify(client, times(3)).putObject(any(PutObjectRequest.class), any(RequestBody.class));
        verify(client, never()).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test void keepsFailureGenericWhenExistingObjectCannotBeRead() throws Exception {
        existingWithoutChecksum(null, "\"legacy-etag\"");
        when(client.getObject(any(GetObjectRequest.class)))
                .thenThrow(S3Exception.builder().statusCode(412).message("provider details").build());

        assertThatThrownBy(() -> new S3OriginalFileStorage(client, FileValidatorTest.properties())
                .store("path/a.pdf", bytes, hash(), OriginalFileType.PDF))
                .isInstanceOfSatisfying(DocumentException.class,
                        failure -> assertThat(failure.code()).isEqualTo("STORAGE_FAILED"))
                .hasMessageNotContaining("provider details");
    }

    private void existingWithoutChecksum(String version, String eTag) {
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(S3Exception.builder().statusCode(412).build());
        when(client.headObject(any(HeadObjectRequest.class))).thenReturn(HeadObjectResponse.builder()
                .contentLength((long) bytes.length).versionId(version).eTag(eTag).build());
    }

    private ResponseInputStream<GetObjectResponse> response(byte[] content) {
        // Preserve the advertised length to exercise early EOF and excess bytes in the stream.
        return new ResponseInputStream<>(GetObjectResponse.builder().contentLength((long) bytes.length).build(),
                new ByteArrayInputStream(content));
    }

    @Test void accessFailureDoesNotAttemptOverwriteOrLeakProviderMessage() throws Exception {
        when(client.putObject(any(PutObjectRequest.class), any(RequestBody.class)))
                .thenThrow(S3Exception.builder().statusCode(403).message("민감한 합성 메시지").build());
        assertThatThrownBy(() -> new S3OriginalFileStorage(client, FileValidatorTest.properties())
                .store("path/a.pdf", bytes, hash(), OriginalFileType.PDF))
                .isInstanceOf(DocumentException.class).hasMessageNotContaining("민감한");
        verify(client, never()).headObject(any(HeadObjectRequest.class));
    }
}
