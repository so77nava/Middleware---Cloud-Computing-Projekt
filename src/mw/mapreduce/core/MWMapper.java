package mw.mapreduce.core;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

import java.io.IOException;

public class MWMapper implements Runnable {

    MWMapContext context;
    @Override
    public void run() {
        MWReader<MWPair<String, String>> reader = this.context.getReader();
        try {
            MWPair<String, String> pair = reader.read();
            while(pair != null){
                map(pair.getKey(),pair.getValue(),this.context);
                pair = reader.read();
            }
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public void setContext(MWMapContext context){
        this.context = context;
    }

    protected void map(String key , String value,MWContext<?> context)  {
        try{
            context.write(key,value);
        }catch(IOException e){
            System.out.printf("map %s-%s couldn't be written to temp file\n",key,value);
        }
    }
}
