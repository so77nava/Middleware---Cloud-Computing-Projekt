package mw.mapreduce;

import mw.mapreduce.core.MWJob;
import mw.mapreduce.core.MWMapContext;
import mw.mapreduce.core.MWMapper;
import mw.mapreduce.core.MWReduceContext;
import mw.mapreduce.core.MWReducer;
import mw.mapreduce.reader.MWMergingReader;
import mw.mapreduce.reader.MWReader;
import mw.mapreduce.reader.MWReduceReader;
import mw.mapreduce.util.MWPair;

import mw.mapreduce.jobs.friendsort.MWFriendSortJob;
import mw.mapreduce.jobs.friendextract.MWFriendExtractJob;
import mw.mapreduce.jobs.friendcount.MWFriendCountJob;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Zentrale Steuerklasse für das lokale MapReduce-Framework.
 *
 * Aufruf:
 *   java -cp <classpath> mw.mapreduce.MWMapReduce <app> <infile> <tmpprefix> <outprefix>
 *
 * Konfiguration:
 *   -Dmw.mappers=<Anzahl Mapper>
 *   -Dmw.reducers=<Anzahl Reducer>
 */
public class MWMapReduce {

    public static void main(String[] args) throws Exception {
        if (args.length != 4) {
            System.err.println("Aufruf: java mw.mapreduce.MWMapReduce <app> <infile> <tmpprefix> <outprefix>");
            System.exit(1);
        }

        String app = args[0];
        String inputFile = args[1];
        String tmpPrefix = args[2];
        String outPrefix = args[3];

        MWJob job = createJob(app);
        job.validate();

        int numMappers = getConfiguredInt("mw.mappers", 4);
        int numReducers = getConfiguredInt("mw.reducers", 2);

        System.out.println("Starte MapReduce-Job '" + app + "' mit " +
                numMappers + " Mappern und " + numReducers + " Reducern.");

        long fileSize = Files.size(Path.of(inputFile));
        System.out.println("Eingabedatei: " + inputFile + " (" + fileSize + " Bytes)");

        Comparator<String> keyComparator = job.getComparator();

        // 1) MAP-PHASE
        runMapPhase(job, inputFile, tmpPrefix, numMappers, numReducers, fileSize, keyComparator);

        // 2) REDUCE-PHASE
        runReducePhase(job, tmpPrefix, outPrefix, numMappers, numReducers, keyComparator);

        System.out.println("MapReduce-Job '" + app + "' abgeschlossen.");
    }

    /**
     * Erzeugt eine Job-Instanz basierend auf der App-Kennung.
     */
    private static MWJob createJob(String app) throws Exception {
        switch (app.toLowerCase()) {
            case "friendsort":
                return new MWFriendSortJob();
            case "friendcount":
                return new MWFriendCountJob();
            case "friendextract":
                return new MWFriendExtractJob();
            default:
                System.out.println("Unbekannte App '" + app + "', verwende generischen MWJob.");
                return new MWJob();
        }
    }

    /**
     * Liest eine ganzzahlige Konfiguration aus System-Properties,
     * mit Defaultwert, falls nicht gesetzt oder ungültig.
     */
    private static int getConfiguredInt(String propertyName, int defaultValue) {
        String val = System.getProperty(propertyName);
        if (val == null || val.isBlank()) {
            return defaultValue;
        }
        try {
            int parsed = Integer.parseInt(val);
            return parsed > 0 ? parsed : defaultValue;
        } catch (NumberFormatException ex) {
            System.err.println("Warnung: Property " + propertyName +
                    "='" + val + "' ist keine gültige Zahl. Verwende Default=" + defaultValue);
            return defaultValue;
        }
    }

    /**
     * Führt die Map-Phase durch:
     *  - teilt die Eingabedatei in Splits auf,
     *  - startet pro Split einen Mapper in einem ExecutorService,
     *  - sorgt dafür, dass alle Mapper abgeschlossen sind.
     */
    private static void runMapPhase(MWJob job,
                                    String inputFile,
                                    String tmpPrefix,
                                    int numMappers,
                                    int numReducers,
                                    long fileSize,
                                    Comparator<String> keyComparator) throws IOException, InterruptedException {

        System.out.println("MAP-PHASE: Starte " + numMappers + " Mapper.");

        // Splits berechnen: möglichst gleich große Byte-Bereiche
        long baseBlockSize = fileSize / numMappers;
        long remainder = fileSize % numMappers;

        ExecutorService mapExecutor = Executors.newFixedThreadPool(numMappers);

        long offset = 0L;
        for (int mapperId = 0; mapperId < numMappers; mapperId++) {
            long blockSize = baseBlockSize + (mapperId == numMappers - 1 ? remainder : 0);

            long start = offset;
            long length = blockSize;

            offset += blockSize;

            // InputReader für diesen Split
            MWReader<MWPair<String, String>> reader =
                    job.createInputReader(inputFile, start, length);

            // MapContext für diesen Mapper
            MWMapContext mapContext =
                    new MWMapContext(reader, tmpPrefix, mapperId, numReducers, keyComparator);

            // Mapper-Instanz erzeugen und Context setzen
            MWMapper mapper = job.createMapper();
            mapper.setContext(mapContext);

            // Mapper im Executor ausführen
            mapExecutor.submit(mapper);
        }

        mapExecutor.shutdown();
        // Lange genug warten; in einer echten Implementierung könnte man hier
        // ein sinnvolles Timeout setzen
        mapExecutor.awaitTermination(Long.MAX_VALUE, TimeUnit.SECONDS);

        System.out.println("MAP-PHASE: Alle Mapper abgeschlossen.");
    }

    /**
     * Führt die Reduce-Phase durch:
     *  - sammelt für jeden Reducer die Zwischendateien aus der Map-Phase,
     *  - baut einen MWMergingReader + MWReduceReader,
     *  - startet pro Reducer einen Reduce-Task.
     */
    private static void runReducePhase(MWJob job,
                                       String tmpPrefix,
                                       String outPrefix,
                                       int numMappers,
                                       int numReducers,
                                       Comparator<String> keyComparator) throws IOException, InterruptedException {

        System.out.println("REDUCE-PHASE: Starte " + numReducers + " Reducer.");

        ExecutorService reduceExecutor = Executors.newFixedThreadPool(numReducers);

        for (int reducerId = 0; reducerId < numReducers; reducerId++) {

            // Liste aller Zwischendateien für diesen Reducer einsammeln
            List<String> inputFilesForReducer = new ArrayList<>();
            for (int mapperId = 0; mapperId < numMappers; mapperId++) {
                String filename = tmpPrefix + "-m" + mapperId + "-r" + reducerId + ".tmp";
                File f = new File(filename);
                if (f.exists() && f.isFile()) {
                    inputFilesForReducer.add(filename);
                }
            }

            if (inputFilesForReducer.isEmpty()) {
                // Dieser Reducer hat nichts zu tun -> optional überspringen
                System.out.println("Reducer " + reducerId + " erhält keine Eingabedaten, wird übersprungen.");
                continue;
            }

            // MergingReader, der alle vorsortierten Map-Ausgaben zusammenführt
            MWMergingReader mergingReader =
                    new MWMergingReader(inputFilesForReducer, keyComparator);

            // ReduceReader, der Schlüssel -> Iterable<Values> gruppiert
            MWReader<MWPair<String, Iterable<String>>> reduceInput =
                    new MWReduceReader(mergingReader);

            // ReduceContext mit Ausgabe-Datei
            MWReduceContext reduceContext =
                    new MWReduceContext(reduceInput, outPrefix, reducerId);

            // Reducer-Instanz mit gesetztem Context
            MWReducer reducer = job.createReducer();
            reducer.setContext(reduceContext);

            reduceExecutor.submit(reducer);
        }

        reduceExecutor.shutdown();
        reduceExecutor.awaitTermination(Long.MAX_VALUE, TimeUnit.SECONDS);

        System.out.println("REDUCE-PHASE: Alle Reducer abgeschlossen.");
    }
}

