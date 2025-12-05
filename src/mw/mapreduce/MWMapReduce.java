package mw.mapreduce;

import mw.mapreduce.core.*;
import mw.mapreduce.reader.MWMergingReader;
import mw.mapreduce.reader.MWReader;
import mw.mapreduce.reader.MWReduceReader;
import mw.mapreduce.util.MWPair;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static java.lang.System.exit;

public class MWMapReduce {

    private static final int NUM_MAPPERS = 4; //TODO Determine with respect to file length
    private static final int NUM_REDUCERS = Math.floorDiv(NUM_MAPPERS , 2);
    private static Path BaseDir = Paths.get(System.getProperty("user.dir"));

    public static void main(String[] args) throws Exception {

        if(!BaseDir.endsWith("src")){
            BaseDir = BaseDir.resolve("src");
        }
        if(args.length != 4){
            System.err.println("Usage: MWMapReduce <app> <infile> <tmpPrefix> <outPrefix>");
            exit(0);
        }
        String jobClassName = args[0];
        String inputFile = args[1];
        String tmpPrefix = args[2];
        String outPrefix = args[3];

        MWJob job = (MWJob) Class.forName(jobClassName).getDeclaredConstructor().newInstance();

        Comparator<MWPair<String,String>> comparator = job.getComparator();

        executeMapPhase(job, inputFile, tmpPrefix, comparator);

        executeReducePhase(job, tmpPrefix, outPrefix, comparator);
    }

    private static void executeMapPhase(MWJob job, String inputFile,
                                        String tmpPrefix, Comparator<MWPair<String,String>> comparator) {

        inputFile = BaseDir.resolve(inputFile).toAbsolutePath().toString();

        long fileSize = new File(inputFile).length();
        long blockSize = fileSize / NUM_MAPPERS;

        // Create ExecutorService
        ExecutorService executor = Executors.newFixedThreadPool(NUM_MAPPERS);
        List<Future<?>> futures = new ArrayList<>();

        for (int i = 0; i < NUM_MAPPERS; i++) {
            long start = i * blockSize;
            long length = (i == NUM_MAPPERS - 1) ? (fileSize - start) : blockSize;

            MWReader<MWPair<String, String>> reader =
                    null;
            try {
                reader = job.createInputReader(inputFile, start, length);
            } catch (IOException e) {
                System.err.println("Error creating input readers: " + e.getMessage());
                exit(1);
            }

            MWMapContext context = new MWMapContext(reader, NUM_REDUCERS,
                    tmpPrefix, i, comparator);

            MWMapper mapper = job.createMapper();
            mapper.setContext(context);

            futures.add(executor.submit(mapper));
        }

        // Wait for all reducers to complete
        for (Future<?> future : futures) {
            try {
                future.get();
            } catch (InterruptedException e) {
                System.err.printf("Interrupted while waiting for task %s to complete\n", future);
            } catch (ExecutionException e) {
                System.err.printf("Future %s threw an exception ", future);

            }
        }

        executor.close();
    }

    private static void executeReducePhase(MWJob job, String tmpPrefix,
                                           String outPrefix, Comparator<MWPair<String,String>> comparator) {
        ExecutorService executor = Executors.newFixedThreadPool(NUM_REDUCERS);
        List<Future<?>> futures = new ArrayList<>();
        String FILE_DIR = "mapreduce_results";
        for (int r = 0; r < NUM_REDUCERS; r++) {

            List<String> inputFiles = new ArrayList<>();
            for (int m = 0; m < NUM_MAPPERS; m++) {
                inputFiles.add(String.format("%s/%s_mapper%d_reducer%d.txt", FILE_DIR,tmpPrefix, m, r));
            }

            MWMergingReader mergingReader;
            MWReduceReader reduceReader = null;
            try {
                mergingReader = new MWMergingReader(inputFiles, comparator);
                reduceReader = new MWReduceReader(mergingReader);
            } catch (IOException e) {
                System.err.println("Error creating merging/reducer readers: " + e.getMessage());
                exit(1);
            }

            MWReduceContext context = new MWReduceContext(reduceReader, r,outPrefix);

            MWReducer reducer = job.createReducer();
            reducer.setContext(context);

            futures.add(executor.submit(reducer));
        }

        // Wait for all reducers to complete
        for (Future<?> future : futures) {
            try {
                future.get();
            } catch (InterruptedException e) {
                System.err.printf("Interrupted while waiting for task %s to complete\n", future);
            } catch (ExecutionException e) {
                System.err.printf("Future %s threw an exception ", future);

            }
        }
        executor.close();
    }
}