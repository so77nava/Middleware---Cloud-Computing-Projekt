package mw.mapreduce.reader;

import java.io.IOException;
import mw.mapreduce.util.MWSplitTextFileInput;
import mw.mapreduce.util.MWPair;

public class MWKeyValueReader implements MWReader<MWPair<String, String>> {

    private MWSplitTextFileInput input;
    private long i = 0;

    public MWKeyValueReader(MWSplitTextFileInput input) {
        this.input = input;
    }

    @Override
    public MWPair<String, String> read() throws IOException {
        String line = input.readLine();
        if (line == null) {
            return null;
        }
        i += 1;
        int tab = line.indexOf("\t");
        String key = tab == -1 ? Long.toString(i) : line.substring(0, tab);
        return new MWPair<>(key, line.substring(tab + 1));
    }
}
