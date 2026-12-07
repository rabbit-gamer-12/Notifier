package com.kodari.modupdatenotifier;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.util.HexFormat;

public final class UpdateReplacement {
    private UpdateReplacement() {}

    public static void main(String[] args) throws Exception {
        if (args.length != 5) throw new IllegalArgumentException("Invalid update arguments");
        long pid = Long.parseLong(args[0]);
        Path target = Path.of(args[1]);
        Path staged = Path.of(args[2]);
        Path work = Path.of(args[3]);
        ProcessHandle.of(pid).ifPresent(process -> process.onExit().join());
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var input = Files.newInputStream(target)) {
            byte[] buffer = new byte[8192];
            int count;
            while ((count = input.read(buffer)) != -1) digest.update(buffer, 0, count);
        }
        if (!HexFormat.of().formatHex(digest.digest()).equals(args[4])) throw new IllegalStateException("Installed JAR changed; update cancelled");
        Files.copy(target, work.resolve("notifier-backup.jar"), StandardCopyOption.REPLACE_EXISTING);
        Path replacement = Files.createTempFile(target.getParent(), ".notifier-update-", ".tmp");
        try {
            Files.copy(staged, replacement, StandardCopyOption.REPLACE_EXISTING);
            try {
                Files.move(replacement, target, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (java.nio.file.AtomicMoveNotSupportedException e) {
                Files.move(replacement, target, StandardCopyOption.REPLACE_EXISTING);
            }
            Files.deleteIfExists(staged);
            System.out.println("Notifier update installed successfully.");
        } finally {
            Files.deleteIfExists(replacement);
        }
    }
}