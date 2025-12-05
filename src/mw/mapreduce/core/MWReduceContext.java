package mw.mapreduce.core;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

public class MWReduceContext implements MWContext<Iterable<String>>{
    private final MWReader<MWPair<String, Iterable<String>>> reader;
    private final int reducerIndex;
    private final String outputPrefix;
    private final List<MWPair<String, String>> outputPairs;

    public MWReduceContext(MWReader<MWPair<String, Iterable<String>>> reader,
                           int reducerIndex,
                           String outputPrefix) {
        this.reader = reader;
        this.reducerIndex = reducerIndex;
        this.outputPrefix = outputPrefix;
        this.outputPairs = new ArrayList<>();
    }

    @Override
    public MWReader<MWPair<String, Iterable<String>>> getReader() {
        return this.reader;
    }

    @Override
    public void write(String key, String value) throws IOException {
        outputPairs.add(new MWPair<>(key, value));
    }

    @Override
    public void outputComplete() throws IOException {
        String FILE_DIR = "mapreduce_results";
        String filename = String.format("%s/%s_reducer%d_output.txt", FILE_DIR, this.outputPrefix, this.reducerIndex);
        Path BaseDir = Paths.get(System.getProperty("user.dir"));
        Path filePath = Paths.get(filename);
        if(!BaseDir.endsWith("src")){
            BaseDir = BaseDir.resolve("src");
            filePath = BaseDir.resolve(filePath);
        }
        Files.createDirectories(filePath.getParent());
        try(BufferedWriter writer = Files.newBufferedWriter(filePath)){
            for(MWPair<String, String> pair : outputPairs){
                writer.write(pair.getKey() + "\t" + pair.getValue());
                writer.newLine();
            }
            writer.flush();
        }
    }
}
