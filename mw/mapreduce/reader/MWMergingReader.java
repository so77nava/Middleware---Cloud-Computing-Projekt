package mw.mapreduce.reader;

import java.io.IOException;
import mw.mapreduce.util.MWPair;
import mw.mapreduce.reader.MWKeyValueReader;

public class MWMergingReader implements MWReader<MWPair<String, String>> {

    private MWKeyValueReader[] inputs;

    public MWMergingReader(MWKeyValueReader[] inputs) {
        this.inputs = inputs;
    }

    @Override
    public MWPair<String, String> read() throws IOException {
        // String line = input.readLine();
        // if (line == null) {
        //     return null;
        // }
        // i += 1;
        // int tab = line.indexOf("\t");
        // String key = tab == -1 ? i.toString() : line.substring(0, tab);
        // return new MWPair<>(key, line.substring(tab + 1));
        return inputs[0].read();
    }
}
