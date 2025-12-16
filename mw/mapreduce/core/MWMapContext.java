package mw.mapreduce.core;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

import mw.mapreduce.util.MWPair;
import mw.mapreduce.reader.MWReader;

public class MWMapContext<VALUETYPE> implements MWContext<VALUETYPE> {

    private final MWReader<MWPair<String, VALUETYPE>> reader;
    private final Comparator<String> keyComparator;
    private final int numberOfReducers;
    private final int mapTaskId;
    private final String outputDirectory;
    private final List<List<MWPair<String, String>>> partitions;

    public MWMapContext(MWReader<MWPair<String, VALUETYPE>> reader, 
                        int mapTaskId, 
                        String outputDirectory, 
                        int numberOfReducers, 
                        Comparator<String> keyComparator) {
        this.reader = reader;
        this.mapTaskId = mapTaskId;
        this.outputDirectory = outputDirectory;
        this.numberOfReducers = numberOfReducers;
        this.keyComparator = keyComparator;
        this.partitions = new ArrayList<>(numberOfReducers);
        for (int i = 0; i < numberOfReducers; i++) {
            partitions.add(new ArrayList<>());
        }
    }

    @Override
    public MWReader<MWPair<String, VALUETYPE>> getReader() {
        return this.reader;
    }

    @Override
    public void write(String key, String value) throws IOException {
        int partitionIndex = Math.abs(key.hashCode()) % numberOfReducers;
        partitions.get(partitionIndex).add(new MWPair<>(key, value));
    }

    @Override
    public void outputComplete() throws IOException {
        for (int i = 0; i < numberOfReducers; i++) {
            List<MWPair<String, String>> partitionData = partitions.get(i);
            partitionData.sort((p1, p2) -> keyComparator.compare(p1.getKey(), p2.getKey()));

            String fileName = String.format("map_%d_red_%d.txt", mapTaskId, i);
            File partitionFile = new File(outputDirectory, fileName);

            try (BufferedWriter writer = new BufferedWriter(new FileWriter(partitionFile))) {
                for (MWPair<String, String> pair : partitionData) {
                    writer.write(pair.getKey() + "\t" + pair.getValue());
                    writer.newLine();
                }
            }
        }
    }
}
