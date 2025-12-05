package mw.mapreduce.reader;

import mw.mapreduce.util.*;
import java.io.IOException;

public class MWKeyValueReader implements MWReader<MWPair<String, String>> {


    private long currentLine = 0;
    private final MWSplitTextFileInput lineSplitter;
    public MWKeyValueReader(String inputFile , long start , long length) throws IOException {
        this.lineSplitter = new MWSplitTextFileInput(inputFile,start,length);
    }
    public MWPair<String, String> read() throws IOException{
        String line = lineSplitter.readLine();
        if(line == null){
            return null;
        }
        var keyValue  = line.split("\t",2);
        String key;
        String value;
        if(keyValue.length == 1){
            key = String.valueOf(currentLine);
            value = keyValue[0];
        }else{
            key = keyValue[0];
            value = keyValue[1];
        }
        currentLine++;
        return new MWPair<>(key,value);
    }
}
