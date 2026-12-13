package com.f5.scholarship_backend.domain.document.service;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.zip.ZipFile;
import org.apache.poi.poifs.filesystem.POIFSFileSystem;
import org.apache.poi.util.LittleEndian;
import org.springframework.stereotype.Component;
import com.f5.scholarship_backend.domain.document.client.DocumentException;
import com.f5.scholarship_backend.domain.document.config.FileProperties;
import com.f5.scholarship_backend.domain.document.enums.OriginalFileType;

@Component
public class FileValidator {
    private static final HexFormat HEX = HexFormat.of();
    private final FileProperties properties;

    public FileValidator(FileProperties properties) { this.properties = properties; }

    public String validateAndHash(byte[] bytes, OriginalFileType type) {
        if (bytes.length > properties.maxFileBytes()) { throw DocumentException.limitExceeded(); }
        if (bytes.length == 0) { throw DocumentException.download(); }
        try {
            boolean valid = switch (type) {
                case PDF -> bytes.length >= 8 && startsWith(bytes, "255044462d");
                case PNG -> bytes.length >= 24 && startsWith(bytes, "89504e470d0a1a0a0000000d49484452");
                case JPEG -> bytes.length >= 4 && startsWith(bytes, "ffd8ff");
                case HWP, DOC -> validOle(bytes, type);
                case HWPX, DOCX, XLSX, PPTX, ZIP -> validZip(bytes, type);
            };
            if (!valid) { throw DocumentException.download(); }
        } catch (IOException | IllegalArgumentException failure) {
            throw DocumentException.download();
        }
        try { return HEX.formatHex(MessageDigest.getInstance("SHA-256").digest(bytes)); }
        catch (java.security.NoSuchAlgorithmException impossible) { throw new IllegalStateException("SHA-256 unavailable", impossible); }
    }

    private static boolean startsWith(byte[] bytes, String signature) {
        byte[] prefix = HEX.parseHex(signature);
        return bytes.length >= prefix.length && Arrays.equals(bytes, 0, prefix.length, prefix, 0, prefix.length);
    }

    private static boolean validOle(byte[] bytes, OriginalFileType type) throws IOException {
        try (var filesystem = new POIFSFileSystem(new ByteArrayInputStream(bytes))) {
            if (type == OriginalFileType.DOC) {
                return validDoc(filesystem);
            }
            try (var header = filesystem.createDocumentInputStream("FileHeader")) {
                byte[] signature = "HWP Document File".getBytes(StandardCharsets.US_ASCII);
                return Arrays.equals(header.readNBytes(32), Arrays.copyOf(signature, 32));
            }
        }
    }

    private static boolean validDoc(POIFSFileSystem filesystem) throws IOException {
        try (var document = filesystem.createDocumentInputStream("WordDocument")) {
            byte[] fib = document.readNBytes(32);
            if (fib.length < 32) {
                return false;
            }
            int identifier = LittleEndian.getUShort(fib, 0);
            int version = LittleEndian.getUShort(fib, 2);
            // Word 6/95 keeps its tables inside WordDocument, including the Far East variant.
            if ((identifier == 0xA5DC || identifier == 0xA697) && version >= 0x0065 && version <= 0x0069) {
                return true;
            }
            if (identifier != 0xA5EC || version < 0x006A) {
                return false;
            }
            int flags = LittleEndian.getUShort(fib, 10);
            String table = (flags & 0x0200) != 0 ? "1Table" : "0Table";
            var root = filesystem.getRoot();
            return root.hasEntry(table) && root.getEntry(table).isDocumentEntry();
        }
    }

    private static boolean validZip(byte[] bytes, OriginalFileType type) throws IOException {
        // Read the central directory without inflating attachment contents.
        var temporary = Files.createTempFile("scholarship-attachment-", ".zip");
        try {
            Files.write(temporary, bytes);
            try (var archive = new ZipFile(temporary.toFile(), java.nio.charset.Charset.forName("IBM437"))) {
                return switch (type) {
                    case HWPX -> hasFile(archive, "Contents/content.hpf")
                            && hasFile(archive, "Contents/header.xml");
                    case DOCX -> hasFile(archive, "[Content_Types].xml") && hasFile(archive, "word/document.xml");
                    case XLSX -> hasFile(archive, "[Content_Types].xml") && hasFile(archive, "xl/workbook.xml");
                    case PPTX -> hasFile(archive, "[Content_Types].xml") && hasFile(archive, "ppt/presentation.xml");
                    case ZIP -> true;
                    default -> false;
                };
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static boolean hasFile(ZipFile archive, String name) {
        var entry = archive.getEntry(name);
        return entry != null && !entry.isDirectory();
    }
}
