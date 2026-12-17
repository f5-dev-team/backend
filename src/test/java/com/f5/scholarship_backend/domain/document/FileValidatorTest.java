package com.f5.scholarship_backend.domain.document;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import com.f5.scholarship_backend.domain.document.config.FileProperties;
import com.f5.scholarship_backend.domain.document.client.DocumentException;
import com.f5.scholarship_backend.domain.document.enums.OriginalFileType;
import com.f5.scholarship_backend.domain.document.service.FileValidator;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.util.LittleEndian;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class FileValidatorTest {
    static FileProperties properties() { return new FileProperties(false, "test-bucket", "ap-northeast-2",
            "scholarship-originals", 1024 * 1024, 10, 2 * 1024 * 1024, Duration.ofSeconds(2)); }
    @Test void rejectsEmptyOversizedHtmlAndWrongExtension() {
        var validator = new FileValidator(properties());
        for (byte[] bytes : new byte[][] {new byte[0], "<html>오류</html>".getBytes(StandardCharsets.UTF_8), new byte[1024 * 1024 + 1]}) {
            assertThatThrownBy(() -> validator.validateAndHash(bytes, OriginalFileType.PDF)).isInstanceOf(DocumentException.class);
        }
        assertThatThrownBy(() -> validator.validateAndHash("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), OriginalFileType.HWP))
                .isInstanceOf(DocumentException.class);
    }
    @Test void distinguishesHwpFromOtherOleFiles() throws Exception {
        var validator = new FileValidator(properties());
        byte[] hwp = ole(true);
        assertThat(validator.validateAndHash(hwp, OriginalFileType.HWP)).hasSize(64);
        assertThatThrownBy(() -> validator.validateAndHash(ole(false), OriginalFileType.HWP)).isInstanceOf(DocumentException.class);
    }
    @Test void validatesAdditionalFormatsAndDistinguishesOfficePackages() throws Exception {
        var validator = new FileValidator(properties());
        for (var type : new OriginalFileType[] {OriginalFileType.JPEG, OriginalFileType.PNG}) {
            var image = new BufferedImage(2, 2, BufferedImage.TYPE_INT_RGB);
            try (var out = new ByteArrayOutputStream()) {
                assertThat(ImageIO.write(image, type.name(), out)).isTrue();
                assertThat(validator.validateAndHash(out.toByteArray(), type)).hasSize(64);
                assertThatThrownBy(() -> validator.validateAndHash(out.toByteArray(), OriginalFileType.PDF))
                        .isInstanceOf(DocumentException.class);
            }
        }
        assertThat(OriginalFileType.fromName(" poster.JPG ")).contains(OriginalFileType.JPEG);
        assertThat(OriginalFileType.fromName("poster.jpeg")).contains(OriginalFileType.JPEG);
        assertThat(validator.validateAndHash(zip("Contents/content.hpf", "Contents/header.xml"), OriginalFileType.HWPX)).hasSize(64);
        assertThat(validator.validateAndHash(zip("[Content_Types].xml", "word/document.xml"), OriginalFileType.DOCX)).hasSize(64);
        assertThat(validator.validateAndHash(zip("[Content_Types].xml", "xl/workbook.xml"), OriginalFileType.XLSX)).hasSize(64);
        assertThat(validator.validateAndHash(zip("[Content_Types].xml", "ppt/presentation.xml"), OriginalFileType.PPTX)).hasSize(64);
        assertThat(validator.validateAndHash(zip("readme.txt"), OriginalFileType.ZIP)).hasSize(64);
        assertThatThrownBy(() -> validator.validateAndHash(zip("[Content_Types].xml", "xl/workbook.xml"), OriginalFileType.DOCX))
                .isInstanceOf(DocumentException.class);
        assertThat(validator.validateAndHash(doc(0xA5EC, 0x00C1, true, "1Table"), OriginalFileType.DOC)).hasSize(64);
        assertThatThrownBy(() -> validator.validateAndHash(ole(true), OriginalFileType.DOC))
                .isInstanceOf(DocumentException.class);
    }

    @Test void acceptsWord6And95WithoutSeparateTableStreams() throws IOException {
        var validator = new FileValidator(properties());
        assertThat(validator.validateAndHash(doc(0xA5DC, 0x0065, false, null), OriginalFileType.DOC)).hasSize(64);
        assertThat(validator.validateAndHash(doc(0xA5DC, 0x0069, false, null), OriginalFileType.DOC)).hasSize(64);
        assertThat(validator.validateAndHash(doc(0xA697, 0x0068, false, null), OriginalFileType.DOC)).hasSize(64);
    }

    @Test void modernDocNeedsTheTableStreamSelectedInItsHeader() throws IOException {
        var validator = new FileValidator(properties());
        assertThat(validator.validateAndHash(doc(0xA5EC, 0x00C1, false, "0Table"), OriginalFileType.DOC)).hasSize(64);
        assertThatThrownBy(() -> validator.validateAndHash(doc(0xA5EC, 0x00C1, true, null), OriginalFileType.DOC))
                .isInstanceOf(DocumentException.class);
        assertThatThrownBy(() -> validator.validateAndHash(doc(0xA5EC, 0x00C1, true, "0Table"), OriginalFileType.DOC))
                .isInstanceOf(DocumentException.class);
        assertThatThrownBy(() -> validator.validateAndHash(doc(0, 0x0065, false, "0Table"), OriginalFileType.DOC))
                .isInstanceOf(DocumentException.class);
    }

    private static byte[] doc(int identifier, int version, boolean selectsTable1, String table) throws IOException {
        byte[] fib = new byte[32];
        LittleEndian.putUShort(fib, 0, identifier);
        LittleEndian.putUShort(fib, 2, version);
        LittleEndian.putUShort(fib, 10, selectsTable1 ? 0x0200 : 0);
        try (var fs = new POIFSFileSystem(); var out = new ByteArrayOutputStream()) {
            fs.createDocument(new ByteArrayInputStream(fib), "WordDocument");
            if (table != null) {
                fs.createDocument(new ByteArrayInputStream(new byte[32]), table);
            }
            fs.writeFilesystem(out);
            return out.toByteArray();
        }
    }

    private static byte[] zip(String... names) throws IOException {
        try (var out = new ByteArrayOutputStream(); var zip = new ZipOutputStream(out)) {
            for (String name : names) {
                zip.putNextEntry(new ZipEntry(name));
                zip.write(1);
                zip.closeEntry();
            }
            zip.finish();
            return out.toByteArray();
        }
    }

    static byte[] ole(boolean hwp) throws Exception {
        try (var fs = new POIFSFileSystem(); var out = new ByteArrayOutputStream()) {
            byte[] header = new byte[256];
            byte[] signature = (hwp ? "HWP Document File" : "다른 문서").getBytes(StandardCharsets.UTF_8);
            System.arraycopy(signature, 0, header, 0, signature.length);
            fs.createDocument(new ByteArrayInputStream(header), "FileHeader");
            fs.writeFilesystem(out); return out.toByteArray();
        }
    }
}
