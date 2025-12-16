package mw.mapreduce.core;

import mw.mapreduce.util.MWPair;
import mw.mapreduce.util.*;
import mw.mapreduce.core.*;
import mw.mapreduce.reader.*;

public class MWJob {
    public MWMapper createMapper(MWMapContext ctx) {//([...]);
        var o = new MWMapper();
        o.setContext(ctx);
        return o;
    }

    public MWReducer createReducer(MWReduceContext ctx) {//([...]);
        var o = new MWReducer();
        o.setContext(ctx);
        return o;
    }

    public MWReader<MWPair<String, String>> createInputReader(String filePath) throws Exception {//[...]
        return new MWKeyValueReader(new MWSplitTextFileInput(filePath, 0, 1000));
    }

    public java.util.Comparator<String> getComparator() {
        return String::compareTo;
    }
}
