package mw.mapreduce.jobs.friendextract;

import java.io.Closeable;
import java.io.IOException;

import mw.mapreduce.reader.MWReader;
import mw.mapreduce.util.MWPair;
import mw.mapreduce.util.MWSplitTextFileInput;

/**
 * Anwendungsspezifischer Reader für friendextract:
 * - liefert jeweils ein vollständiges Nutzerprofil als Datensatz
 * - Profilanfang wird über <title> erkannt
 * - wenn ein Profil im eigenen Block beginnt, wird es vollständig gelesen,
 *   auch wenn es über das Blockende hinausgeht (forceReadLine()).
 *
 * WICHTIG:
 * - Wenn ein Split mitten in ein Profil fällt, wird bis zum nächsten Profilanfang
 *   (<title>) geskippt, damit Profile nicht doppelt verarbeitet werden.
 */
public class MWFriendExtractProfileReader implements MWReader<MWPair<String, String>>, Closeable {

    private final MWSplitTextFileInput input;

    /** Laufende Profilnummer (relativ zu diesem Reader/Split). */
    private long profileCounter = 0L;

    /** True, wenn wir beim ersten read() evtl. erst zum nächsten Profilanfang skippen müssen. */
    private final boolean mustSkipToNextProfileStart;

    /** Interner Puffer: falls wir beim Profilende bereits die nächste <title>-Zeile gelesen haben. */
    private String lookaheadTitleLine = null;

    public MWFriendExtractProfileReader(String filename, long start, long length) throws IOException {
        this.input = new MWSplitTextFileInput(filename, start, length);
        // Wenn start > 0, können wir mitten im Profil landen -> skippen bis nächstes <title>
        this.mustSkipToNextProfileStart = (start > 0);
    }

    @Override
    public MWPair<String, String> read() throws IOException {
        // 1) Profilanfang finden: <title>
        String line;

        // Falls wir eine <title>-Zeile aus dem letzten Read als Lookahead haben, verwenden wir sie sofort.
        if (lookaheadTitleLine != null) {
            line = lookaheadTitleLine;
            lookaheadTitleLine = null;
        } else {
            line = readLinePreferBlock();
        }

        // Beim ersten Datensatz eines Splits (start>0): bis zum nächsten <title> skippen
        if (mustSkipToNextProfileStart && profileCounter == 0) {
            while (line != null && !isProfileStart(line)) {
                line = readLinePreferBlock();
            }
        } else {
            while (line != null && !isProfileStart(line)) {
                line = readLinePreferBlock();
            }
        }

        if (line == null) {
            return null; // kein Profil mehr
        }

        // 2) Profil sammeln: ab <title> bis vor nächste <title> oder EOF
        StringBuilder sb = new StringBuilder(16_384);
        sb.append(line).append('\n');

        while (true) {
            String next = readLineWithForceIfNeeded();
            if (next == null) {
                // EOF
                break;
            }
            if (isProfileStart(next)) {
                // Beginn des nächsten Profils -> merken und aktuelles Profil beenden
                lookaheadTitleLine = next;
                break;
            }
            sb.append(next).append('\n');
        }

        profileCounter++;
        String key = Long.toString(profileCounter);
        String value = sb.toString();

        return new MWPair<>(key, value);
    }

    /**
     * Liest innerhalb des Blocks (readLine). Wenn das null liefert, probieren wir nicht automatisch force,
     * weil das hier nur für Profilvollendung genutzt werden soll.
     */
    private String readLinePreferBlock() throws IOException {
        return input.readLine();
    }

    /**
     * Liest zunächst readLine() (im Block). Wenn das null liefert, kann das Blockende bedeuten.
     * Für friendextract gilt:
     * - Wenn wir gerade ein Profil lesen, müssen wir ggf. über Blockende hinaus mit forceReadLine() weiterlesen.
     *
     * Daher: wenn readLine() null ist, versuchen wir forceReadLine().
     */
    private String readLineWithForceIfNeeded() throws IOException {
        String s = input.readLine();
        if (s != null) {
            return s;
        }
        // Blockende erreicht -> nun forceReadLine() versuchen
        return input.forceReadLine();
    }

    private boolean isProfileStart(String line) {
        // data.readme: Profilanfang über <title>
        return line != null && line.contains("<title>");
    }

    @Override
    public void close() throws IOException {
        input.close();
    }
}

