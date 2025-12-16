package mw.mapreduce.core;

import java.io.IOException;

import mw.mapreduce.util.MWPair;

public class MWReducer implements Runnable {
    private MWReduceContext context;

    public void run() {
        try {
            MWPair<String, Iterable<String>> kv;
            while ((kv = (MWPair<String, Iterable<String>>)context.getReader().read()) != null) {
                this.reduce(kv.getKey(), kv.getValue(), context);
            }
            context.outputComplete();
        } catch (IOException ioe) {
            System.out.println("IOE Exception in reducer");
            ioe.printStackTrace();
        } catch (Exception e) {
            System.out.println("Exception in reducer");
            e.printStackTrace();
        }
    }

    public void setContext(MWReduceContext context) {
        this.context = context;
    }

    protected void reduce(String key, Iterable<String> values,
                            MWContext<?> context) throws Exception {
        for (String val : values) {
            context.write(key, val);
        }
    }
}
