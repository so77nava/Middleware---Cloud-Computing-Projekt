package mw.mapreduce.core;

import java.io.IOException;
import mw.mapreduce.util.MWPair;

public class MWMapper implements Runnable {
    private MWMapContext context;

    public void run() {
        try {
            MWPair<String, String> kv;
            while ((kv = (MWPair<String, String>)context.getReader().read()) != null) {
                this.map(kv.getKey(), kv.getValue(), context);
            }
            context.outputComplete();
        } catch (IOException ioe) {
            System.out.println("IOE Exception in mapper");
        } catch (Exception e) {
            System.out.println("Exception in mapper");
        }
    }

    public void setContext(MWMapContext context) {
        this.context = context;
    }

    protected void map(String key, String value, MWContext<?> context) throws Exception {
        context.write(key, value);
    }
}
