package mw.mapreduce.core;

import mw.mapreduce.reader.MWMergingReader;
import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class MWMapContext implements MWContext<String> {
    private final MWReader<MWPair<String, String>> reader;
    private final int numReducers;
    private final String tmpPrefix;
    private final int mapperIndex;
    private final Comparator<MWPair<String,String>> comparator;

    private final List<List<MWPair<String, String>>> partitions;

    public MWMapContext(MWReader<MWPair<String, String>> reader,
                        int numReducers,
                        String tmpPrefix,
                        int mapperIndex,
                        Comparator<MWPair<String,String>> comparator){
        this.reader = reader;
        this.numReducers = numReducers;
        this.partitions = new ArrayList<>(numReducers);
        for (int i = 0; i < numReducers; i++) {
            this.partitions.add(new ArrayList<>());
        }
        this.tmpPrefix = tmpPrefix;
        this.mapperIndex = mapperIndex;
        this.comparator = comparator;
    }

    @Override
    public MWReader<MWPair<String, String>> getReader() {
        return this.reader;
    }

    public void write(String key, String value){
        int partition = Math.abs(key.hashCode() % numReducers);
        partitions.get(partition).add(new MWPair<>(key, value));
    }

    public void outputComplete() throws IOException {
        for(List<MWPair<String, String>> partition : partitions){
            partition.sort(Comparator.comparing((MWPair<String,String> e) -> e, comparator)
                    .thenComparingInt(partition::indexOf));
            writePartition(partition,partitions.indexOf(partition));
        }
    }

    private void writePartition(List<MWPair<String, String>> partition , int reducerIndex) throws IOException {
        String FILE_DIR = "mapreduce_results";
        String filename = String.format("%s/%s_mapper%d_reducer%d.txt", FILE_DIR, this.tmpPrefix, this.mapperIndex,
                reducerIndex);
        Path BaseDir = Paths.get(System.getProperty("user.dir"));
        Path filePath = Paths.get(filename);
        if(!BaseDir.endsWith("src")){
            BaseDir = BaseDir.resolve("src");
            filePath =  BaseDir.resolve(filePath);
        }
        Files.createDirectories(filePath.getParent());
        try(BufferedWriter writer = Files.newBufferedWriter(filePath)){
            for(MWPair<String, String> pair : partition){
                writer.write(pair.getKey() + "\t" + pair.getValue());
                writer.newLine();
            }
            writer.flush();
        }
    }
}
