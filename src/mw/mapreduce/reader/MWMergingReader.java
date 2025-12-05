package mw.mapreduce.reader;

import mw.mapreduce.util.MWPair;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

public class MWMergingReader implements MWReader<MWPair<String,String>> {

    private static class FileEntry {
        BufferedReader reader;
        MWPair<String, String> currentPair;
        int fileIndex;

        FileEntry(BufferedReader reader, int fileIndex) {
            this.reader = reader;
            this.fileIndex = fileIndex;
        }
    }

    private final PriorityQueue<FileEntry> queue;

    public MWMergingReader(List<String> inputFiles, Comparator<MWPair<String,String>> comparator) throws IOException {
        this.queue = new PriorityQueue<>(
                Comparator.comparing((FileEntry e) -> e.currentPair, comparator)
                        .thenComparingInt(e -> e.fileIndex)
        );
        for (int i = 0; i < inputFiles.size(); i++) {
            BufferedReader reader = new BufferedReader(new FileReader(inputFiles.get(i)));
            FileEntry entry = new FileEntry(reader, i);
            if (readNextPair(entry)) {
                queue.offer(entry);
            } else {
                reader.close();
            }
        }
    }

    private boolean readNextPair(FileEntry entry) throws IOException {
        String line = entry.reader.readLine();
        if (line == null) {
            return false;
        }
        String[] parts = line.split("\t", 2);
        entry.currentPair = new MWPair<>(parts[0], parts.length > 1 ? parts[1] : "");
        return true;
    }

    @Override
    public MWPair<String, String> read() throws IOException {
        if (queue.isEmpty()) {
            return null;
        }

        FileEntry entry = queue.poll();
        MWPair<String, String> result = entry.currentPair;

        if (readNextPair(entry)) {
            queue.offer(entry);
        } else {
            entry.reader.close();
        }

        return result;
    }
}
