package com.project.template.common.file;

import java.io.BufferedInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;

import com.project.template.common.exception.BusinessException;
import com.project.template.common.exception.CommonErrorCode;

/**
 * 업로드 파일의 실제 매직 바이트(시그니처)가 선언된 확장자와 일치하는지 검증한다.
 * <p>
 * 확장자 화이트리스트만 검사하면 실행 파일·HTML 등을 {@code .png}/{@code .pdf}/{@code .txt} 로 위장해 올릴 수 있다.
 * 스트림의 앞부분({@value #SAMPLE_BYTES}바이트)만 읽어 검사한 뒤 {@code reset()} 으로 되감아 반환한다.
 */
final class FileSignatureValidator {

    private static final int SAMPLE_BYTES = 512;

    private static final byte[] PDF = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PNG = {(byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF};
    private static final byte[] GIF87A = "GIF87a".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] GIF89A = "GIF89a".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] ZIP_LOCAL = {0x50, 0x4B, 0x03, 0x04};
    private static final byte[] ZIP_EMPTY = {0x50, 0x4B, 0x05, 0x06};
    private static final byte[] ZIP_SPANNED = {0x50, 0x4B, 0x07, 0x08};
    private static final byte[] OLE2 = {(byte) 0xD0, (byte) 0xCF, 0x11, (byte) 0xE0, (byte) 0xA1, (byte) 0xB1, 0x1A, (byte) 0xE1};

    private FileSignatureValidator() {
    }

    /**
     * 앞부분 바이트를 읽어 확장자별 시그니처를 검증하고, 처음 위치로 되감은 스트림을 돌려준다.
     * 알 수 없는(고객사가 추가한) 확장자는 통과시킨다.
     */
    static InputStream validateAndRewind(InputStream source, String ext) throws IOException {
        BufferedInputStream buffered = source instanceof BufferedInputStream bis ? bis : new BufferedInputStream(source, SAMPLE_BYTES * 2);
        buffered.mark(SAMPLE_BYTES + 1);
        byte[] header = new byte[SAMPLE_BYTES];
        int read = readUpTo(buffered, header);
        buffered.reset();

        if (!matches(ext, header, read)) {
            throw new BusinessException(CommonErrorCode.INVALID_INPUT, "file", "파일 내용이 확장자와 일치하지 않습니다.");
        }
        return buffered;
    }

    private static int readUpTo(InputStream in, byte[] buf) throws IOException {
        int total = 0;
        while (total < buf.length) {
            int n = in.read(buf, total, buf.length - total);
            if (n < 0) {
                break;
            }
            total += n;
        }
        return total;
    }

    private static boolean matches(String ext, byte[] data, int len) {
        return switch (ext) {
            case "pdf" -> startsWith(data, len, PDF);
            case "png" -> startsWith(data, len, PNG);
            case "jpg", "jpeg" -> startsWith(data, len, JPEG);
            case "gif" -> startsWith(data, len, GIF87A) || startsWith(data, len, GIF89A);
            case "zip", "xlsx", "docx", "pptx" -> startsWith(data, len, ZIP_LOCAL)
                    || startsWith(data, len, ZIP_EMPTY) || startsWith(data, len, ZIP_SPANNED);
            case "xls" -> startsWith(data, len, OLE2);
            case "txt", "csv" -> hasNoNulByte(data, len);
            default -> true;
        };
    }

    private static boolean startsWith(byte[] data, int len, byte[] prefix) {
        if (len < prefix.length) {
            return false;
        }
        for (int i = 0; i < prefix.length; i++) {
            if (data[i] != prefix[i]) {
                return false;
            }
        }
        return true;
    }

    private static boolean hasNoNulByte(byte[] data, int len) {
        for (int i = 0; i < len; i++) {
            if (data[i] == 0x00) {
                return false;
            }
        }
        return true;
    }
}
