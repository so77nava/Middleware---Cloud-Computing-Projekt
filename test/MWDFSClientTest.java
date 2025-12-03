import mw.dfsclient.MWDFSClient;
import org.junit.jupiter.api.*;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.security.MessageDigest;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
public class MWDFSClientTest {
    private static final String NAMENODE = "cip5a0.cip.cs.fau.de";
    private static final Path BASE_DIR = Paths.get("testfiles");
    private static final Path CLIENT_DIR = BASE_DIR.resolve("MWDFSClient");
    private static final Path UPLOADS_DIR = CLIENT_DIR.resolve("uploads");
    private static final Path DOWNLOADS_DIR = CLIENT_DIR.resolve("downloads");
    private static final int ONE_MIB = 1048576;

    private static MWDFSClient client;

    @BeforeAll
    public static void setupAll() throws IOException {
        client = new MWDFSClient(NAMENODE);
        Files.createDirectories(CLIENT_DIR);
        Files.createDirectories(UPLOADS_DIR);
        Files.createDirectories(DOWNLOADS_DIR);
        System.out.println("Test directories created: " + UPLOADS_DIR + " and " + DOWNLOADS_DIR);
    }

    @AfterAll
    public static void tearDownAll() throws IOException {
        deleteDirectory(CLIENT_DIR.toFile());
        System.out.println("Test directories cleaned up.");
    }

    @Test
    @Order(1)
    public void testUploadDownload1MiB() throws Exception {
        System.out.println("\n=== Test 1: Upload and Download 1 MiB file ===");

        String filename = "test1.dat";
        Path uploadPath = UPLOADS_DIR.resolve(filename);
        Path downloadPath = DOWNLOADS_DIR.resolve(filename);

        createRandomFile(uploadPath, ONE_MIB);

        client.processCommand(new String[]{"upload", uploadPath.toString(), "3"});

        client.processCommand(new String[]{"download", downloadPath.toString()});

        assertTrue(Files.exists(downloadPath), "Downloaded file should exist");
        assertFilesEqual(uploadPath, downloadPath);

        System.out.println("Test 1 passed: 1 MiB file uploaded and downloaded successfully.");
    }

    @Test
    @Order(2)
    public void testUpload1MiBAppend0_5MiB() throws Exception {
        System.out.println("\n=== Test 2: Upload 1 MiB, Append 0.5 MiB ===");

        String filename = "test2.dat";
        Path uploadPath = UPLOADS_DIR.resolve(filename);
        Path downloadPath = DOWNLOADS_DIR.resolve(filename);

        createRandomFile(uploadPath, ONE_MIB);
        client.processCommand(new String[]{"upload", uploadPath.toString(), "3"});

        appendRandomData(uploadPath, ONE_MIB / 2);
        client.processCommand(new String[]{"upload", uploadPath.toString(), "3"});

        client.processCommand(new String[]{"download", downloadPath.toString()});

        assertTrue(Files.exists(downloadPath), "Downloaded file should exist");
        assertFilesEqual(uploadPath, downloadPath);

        System.out.println("Test 2 passed: 1 MiB + 0.5 MiB file uploaded and downloaded successfully.");
    }

    @Test
    @Order(3)
    public void testUpload0_5MiBAppend1MiBAppend0_5MiB() throws Exception {
        System.out.println("\n=== Test 3: Upload 0.5 MiB, Append 1 MiB, Append 0.5 MiB ===");

        String filename = "test3.dat";
        Path uploadPath = UPLOADS_DIR.resolve(filename);
        Path downloadPath = DOWNLOADS_DIR.resolve(filename);

        createRandomFile(uploadPath, ONE_MIB / 2);
        client.processCommand(new String[]{"upload", uploadPath.toString(), "3"});

        appendRandomData(uploadPath, ONE_MIB);
        client.processCommand(new String[]{"upload", uploadPath.toString(), "3"});

        appendRandomData(uploadPath, ONE_MIB / 2);
        client.processCommand(new String[]{"upload", uploadPath.toString(), "3"});

        client.processCommand(new String[]{"download", downloadPath.toString()});

        assertTrue(Files.exists(downloadPath), "Downloaded file should exist");
        assertFilesEqual(uploadPath, downloadPath);

        System.out.println("Test 3 passed: 0.5 MiB + 1 MiB + 0.5 MiB file uploaded and downloaded successfully.");
    }

    @Test
    @Order(4)
    public void testListFiles() throws Exception {
        System.out.println("\n=== Test 4: List Files ===");

        client.processCommand(new String[]{"list"});

        System.out.println("Test 4 passed: Files listed successfully.");
    }

    @Test
    @Order(5)
    public void testRemoveAllFiles() throws Exception {
        System.out.println("\n=== Test 5: Remove All Files ===");

        String[] filenames = {"test1.dat", "test2.dat", "test3.dat"};

        for (String filename : filenames) {
            Path filePath = UPLOADS_DIR.resolve(filename);
            client.processCommand(new String[]{"remove", filePath.toString()});
            System.out.println("Removed: " + filename);
        }

        System.out.println("Test 5 passed: All files removed successfully.");
    }

    private static void createRandomFile(Path path, int size) throws IOException {
        byte[] data = new byte[size];
        new Random().nextBytes(data);
        Files.write(path, data);
        System.out.println("Created file: " + path + " (" + size + " bytes)");
    }

    private static void appendRandomData(Path path, int size) throws IOException {
        byte[] data = new byte[size];
        new Random().nextBytes(data);
        try (FileOutputStream fos = new FileOutputStream(path.toFile(), true)) {
            fos.write(data);
            fos.getFD().sync();
        }
        System.out.println("Appended " + size + " bytes to: " + path);
    }

    private static void assertFilesEqual(Path file1, Path file2) throws Exception {
        long size1 = Files.size(file1);
        long size2 = Files.size(file2);
        assertEquals(size1, size2, "File sizes should match");

        String hash1 = calculateFileHash(file1);
        String hash2 = calculateFileHash(file2);
        assertEquals(hash1, hash2, "File contents (hashes) should match");

        System.out.println("Files are equal: " + file1.getFileName() + " == " + file2.getFileName() +
                         " (Size: " + size1 + " bytes, Hash: " + hash1 + ")");
    }

    private static String calculateFileHash(Path path) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream fis = Files.newInputStream(path)) {
            byte[] buffer = new byte[8192];
            int bytesRead;
            while ((bytesRead = fis.read(buffer)) != -1) {
                md.update(buffer, 0, bytesRead);
            }
        }
        byte[] hashBytes = md.digest();
        StringBuilder sb = new StringBuilder();
        for (byte b : hashBytes) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private static void deleteDirectory(File directory) throws IOException {
        if (!directory.exists()) {
            return;
        }

        File[] files = directory.listFiles();
        if (files != null) {
            for (File file : files) {
                if (file.isDirectory()) {
                    deleteDirectory(file);
                } else {
                    if (!file.delete()) {
                        System.err.println("Failed to delete file: " + file);
                    }
                }
            }
        }

        if (!directory.delete()) {
            System.err.println("Failed to delete directory: " + directory);
        }
    }
}

