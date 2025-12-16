package mw.mapreduce;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.io.IOException;

import mw.mapreduce.core.*;
import mw.mapreduce.util.*;
import mw.mapreduce.reader.*;
import mw.mapreduce.jobs.friendsort.MWFriendSortJob;

public class MWMapReduce {

    public static void main(String[] argv) {
        if (argv.length != 4) {
            System.out.println("Needs arguments <app> <infile> <tmpprefix> <outprefix>");
            return;
        }
        MWJob job = null;
        switch (argv[0]) {
        case "friendsort":
            job = new MWFriendSortJob();
            break;
        }
        ExecutorService es = Executors.newSingleThreadExecutor();
        try {
        long bytesPerMapper = Files.size(Paths.get(argv[1])) / 3;
        for (int i = 0; i < 3; i++) {
            MWReader reader = new MWKeyValueReader(new MWSplitTextFileInput(argv[1], i*bytesPerMapper, bytesPerMapper));
            MWMapper m = job.createMapper(new MWMapContext(reader, i, argv[2], 3, job.getComparator()));
            es.submit(m);
        }
        for (int i = 0; i < 3; i++) {
            MWKeyValueReader[] inputs = new MWKeyValueReader[3];
            for (int j = 0; j < 3; j++) {
                String filename = String.format("%s/map_%d_red_%d.txt", argv[2], i, j);
                inputs[j] = new MWKeyValueReader(new MWSplitTextFileInput(filename, 0, Files.size(Paths.get(filename))));
            }
            MWReader reader = new MWMergingReader(inputs);
            MWReducer r = job.createReducer(new MWReduceContext(reader, argv[3], i));
            es.submit(r);
        }
        } catch (IOException ioe) {
            System.out.println("IOE Exception in main");
            ioe.printStackTrace();
            
        }
        es.shutdown();
    }

}
