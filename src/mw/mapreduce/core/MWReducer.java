package mw.mapreduce.core;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;

import java.io.IOException;


public class MWReducer implements Runnable {

    MWReduceContext context;
    @Override
    public void run() {
        try {
            MWReader<MWPair<String, Iterable<String>>> reader = context.getReader();
            MWPair<String, Iterable<String>> pair;
            while ((pair = reader.read()) != null) {
                reduce(pair.getKey(), pair.getValue(), context);
            }
            context.outputComplete();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public void setContext(MWReduceContext context){
        this.context = context;
    }

    protected void reduce(String key , Iterable<String> values,MWContext<?> context)  {
        try{
            for(String value : values){
                context.write(key,value);
            }
        }catch(IOException e){
            System.out.printf("reduce %s-%s couldn't be written to temp file\n",key,values);
        }
    }
}