package com.wmssim.kernel.layout;

import com.wmssim.kernel.model.Cell;
import com.wmssim.kernel.model.Edge;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;

/** 布局哈希：对规范化图（排序后的格子与边）做 SHA-256，与 YAML 文本格式无关。 */
public final class LayoutHash {

    private LayoutHash() {
    }

    public static String of(LayoutSpec spec) {
        StringBuilder canonical = new StringBuilder(256);
        canonical.append("name=").append(spec.name())
                .append(";size=").append(spec.width()).append('x').append(spec.height())
                .append('\n');

        spec.cells().stream()
                .sorted(Comparator.comparing(Cell::pos))
                .forEach(cell -> canonical
                        .append(cell.pos().x()).append(',').append(cell.pos().y()).append(',')
                        .append(cell.kind().name()).append(',')
                        .append(cell.deadEnd() ? '1' : '0')
                        .append(cell.bypass() ? '1' : '0')
                        .append(cell.waiting() ? '1' : '0')
                        .append('\n'));

        spec.edges().stream()
                .sorted(Comparator.comparing(Edge::from).thenComparing(Edge::to))
                .forEach(edge -> canonical
                        .append(edge.from().x()).append(',').append(edge.from().y()).append('>')
                        .append(edge.to().x()).append(',').append(edge.to().y())
                        .append('\n'));

        return sha256(canonical.toString());
    }

    public static String sha256(String text) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] bytes = digest.digest(text.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(bytes.length * 2);
            for (byte b : bytes) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16));
                hex.append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("JVM 不支持 SHA-256", e);
        }
    }
}
