package mw.mapreduce.jobs.MWFriendExtractJob;

import mw.mapreduce.core.MWContext;
import mw.mapreduce.core.MWMapper;

import java.io.IOException;

public class MWFriendExtractMapper extends MWMapper {

    @Override
    protected void map(String key , String value, MWContext<String> context)  {
        try{
            context.write(key,value);
            context.write(value,key);
        }catch(IOException e){
            System.out.printf("map %s-%s couldn't be written to temp file\n",key,value);
        }
    }
}