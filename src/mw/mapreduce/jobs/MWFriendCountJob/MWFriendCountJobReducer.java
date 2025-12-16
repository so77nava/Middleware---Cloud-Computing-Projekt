package mw.mapreduce.jobs.MWFriendCountJob;

import mw.mapreduce.core.MWContext;
import mw.mapreduce.core.MWReducer;

import java.io.IOException;

public class MWFriendCountJobReducer extends MWReducer {

    @Override
    protected void reduce(String key , Iterable<String> values, MWContext<Iterable<String>> context)  {
        String name = null;
        long friendsCount = 0;
        try{
            for(String value : values){
                if(value.startsWith("|") ){
                    name = value.substring(1);
                    continue;
                }
                friendsCount += 1;
            }
            context.write(name,String.valueOf(friendsCount));

        }catch(IOException e){
            System.out.printf("reduce %s-%s couldn't be written to temp file\n",key,values);
        }
    }
}
