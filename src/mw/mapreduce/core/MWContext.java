package mw.mapreduce.core;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

import java.io.IOException;

public interface MWContext<VALUETYPE> {
    /**
     * Provides reader for input data
     */
    MWReader<MWPair<String, VALUETYPE>> getReader();

    /**
     * Writes output key-value pair
     */
    void write(String key, String value) throws IOException;

    /**
     * Signals completion of task output
     */
    void outputComplete() throws IOException;
}