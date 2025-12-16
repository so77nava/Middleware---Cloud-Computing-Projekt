package mw.mapreduce.core;

import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;

import mw.mapreduce.util.MWPair;
import mw.mapreduce.reader.MWReader;

public class MWReduceContext<VALUETYPE> implements MWContext<VALUETYPE> {

    private MWReader<MWPair<String, VALUETYPE>> reader;
    private BufferedWriter writer;

    public MWReduceContext(MWReader<MWPair<String, VALUETYPE>> reader, String outputDir, int reducerId) throws IOException {
        this.reader = reader;
        this.writer = new BufferedWriter(new FileWriter(new File(outputDir, String.format("red_%d_out", reducerId))));
    }

    @Override
    public MWReader<MWPair<String, VALUETYPE>> getReader() {
        return this.reader;
    }

    @Override
    public void write(String key, String value) throws IOException {
        writer.write(key + "\t" + value);
        writer.newLine();
    }

    @Override
    public void outputComplete() throws IOException {
        writer.close();
    }
}
