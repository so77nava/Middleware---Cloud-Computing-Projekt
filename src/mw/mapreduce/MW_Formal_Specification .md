# MWMapReduce_Formal_Specification
Formale Systemspezifikation für das MapReduce-Framework (Übung 4 Middleware – Cloud Computing)

---

## 1. Ziel und Geltungsbereich

In diesem Abschnitt wird kurz der Zweck des Systems beschrieben.

Das zu implementierende System ist ein lokales, mehrfädiges MapReduce-Framework in Java, das als stark vereinfachtes, aber kompatibles Modell zur MapReduce-Idee von Apache Hadoop dient. Es soll:

- generische MapReduce-Jobs ausführen,
- Eingabedaten in Blöcke aufteilen,
- mehrere Mapper- und Reducer-Threads verwenden,
- Zwischenergebnisse sortiert und partitioniert verwalten,
- mehrere konkrete Anwendungen (friendsort, friendextract, friendcount) unterstützen.

Das System ist ein reines Single-Node-Framework (kein Verteilen über mehrere Maschinen).

---

## 2. Systemübersicht

Zur Einordnung folgt zunächst eine knappe, textuelle Systemübersicht.

Ein MapReduce-Job durchläuft die klassischen Phasen:

1. **Input-Phase**
   - Die Eingabedatei wird in Blöcke gesplittet (pro Mapper ein Block).
   - Jeder Block wird durch einen `MWReader` als Strom von Schlüssel-Wert-Paaren bereitgestellt.

2. **Map-Phase**
   - Für jeden Block läuft ein `MWMapper` in einem eigenen Thread.
   - Der Output sind Zwischenergebnisse (Key/Value), partitioniert nach Ziel-Reducer und innerhalb jeder Partition sortiert.

3. **Shuffle-/Merge-Phase**
   - Für jeden Reducer werden alle zugehörigen Mapper-Ausgabedateien per `MWMergingReader` zusammengeführt.
   - Das Ergebnis ist ein global sortierter Strom von Key/Value-Paaren je Reducer.

4. **Reduce-Phase**
   - Für jeden Reducer läuft ein `MWReducer` in einem eigenen Thread.
   - Die Eingabe ist ein Reader, der gruppierte Werte pro Schlüssel bereitstellt (`MWReduceReader`).
   - Der Output sind finale Ergebnisdateien.

5. **Ausgabe**
   - Pro Reducer entsteht genau eine Ausgabedatei mit Endergebnissen.

---

## 3. Paket- und Klassenübersicht

Zur besseren Strukturierung werden hier zunächst die Pakete und deren Hauptklassen aufgeführt.

### 3.1 Paket `mw.mapreduce.reader`

In diesem Paket wird die gesamte Reader-Funktionalität gekapselt.

- `MWReader<T>`
  - Generische Schnittstelle zum sequentiellen Lesen von Datensätzen.
- `MWKeyValueReader`
  - Implementierung von `MWReader<MWPair<String,String>>` für Textdateien mit tab-separierten Key/Value-Paaren.
- `MWMergingReader`
  - Reader, der mehrere vorsortierte Textdateien zu einem global sortierten Strom zusammenführt.
- `MWReduceReader` (gegeben)
  - Adapter, der sortierte Key/Value-Paare zu `Key -> Iterable<Values>` gruppiert.

Dabei wird als Hilfsklasse `MWSplitTextFileInput` (im Paket `mw.mapreduce.util`, gegeben) genutzt.

---

### 3.2 Paket `mw.mapreduce.core`

In diesem Paket liegen die Kernelemente des Frameworks.

- `MWContext<VALUETYPE>` (Interface)
  - Abstrakter Kontext für Map und Reduce.
- `MWMapContext`
  - Kontext für Mapper inkl. Partitionierung, Sortierung und Datei-Output.
- `MWReduceContext`
  - Kontext für Reducer, schreibt finale Ausgabedaten.
- `MWMapper`
  - Basisklasse für Mapper, implementiert `Runnable`.
- `MWReducer`
  - Basisklasse für Reducer, implementiert `Runnable`.
- `MWJob`
  - Factory/Job-Beschreibung für Mapper, Reducer, Input-Reader und Comparator.

---

### 3.3 Paket `mw.mapreduce`

In diesem Paket befindet sich die Steuerlogik des Frameworks.

- `MWMapReduce`
  - Einstiegspunkt (Main-Klasse) für den MapReduce-Lauf über die Kommandozeile.

---

### 3.4 Paket `mw.mapreduce.jobs.*`

In diesem Paket liegen die konkreten MapReduce-Anwendungen.

- `mw.mapreduce.jobs.friendsort`
  - Anwendung zur Sortierung von Freundschaftszahlen.
- `mw.mapreduce.jobs.friendextract` (optional)
  - Anwendung zur Extraktion von Freundschaftsbeziehungen aus HTML-Profilen.
- `mw.mapreduce.jobs.friendcount`
  - Anwendung zur Zusammenführung von Freundschaftsbeziehungen und Namen.

Jede Anwendung hat eigene `MWMapper`-/`MWReducer`-Subklassen und eine `MWJob`-Subklasse.

---

## 4. Schnittstellen- und Klassenspezifikationen

In diesem Abschnitt werden die wichtigsten Schnittstellen und Klassen mit ihren Anforderungen beschrieben.

### 4.1 `MWReader<T>`

**Paket:** `mw.mapreduce.reader`

**Zweck:**  
Abstrakte Schnittstelle zum Lesen eines Stroms von Datensätzen.

**Signatur (vereinfacht):**
```java
public interface MWReader<T> {
    /**
     * Liest den nächsten Datensatz oder gibt null zurück,
     * wenn das Ende des Eingabestroms erreicht ist.
     */
    T read() throws IOException;
}
```

**Anforderungen:**

- Jeder Aufruf von `read()` liefert das nächste Element oder `null` bei EOF.
- Implementierungen müssen ressourcenschonend arbeiten (z. B. gepufferte Streams).
- Implementierungen sind nicht zwingend thread-sicher; Zugriffe erfolgen sequenziell.

---

### 4.2 `MWKeyValueReader`

**Paket:** `mw.mapreduce.reader`

**Zweck:**  
Einlesen von Textdateien als `MWPair<String,String>`, Trennung über Tabulator.

**Datenmodell:**

- Eingabe: Textdatei, zeilenweise.
- Trennzeichen: `	` (Tab).
- Ausgabe: `MWPair<String,String>`, wobei:
  - `key = Teil vor dem Tab`,
  - `value = Teil nach dem Tab`.
- Falls kein Schlüssel vorhanden ist (kein Tab oder leerer Schlüssel), wird als Schlüssel die relative Zeilennummer verwendet (als `String`).

**Anforderungen:**

- Verwendet intern `MWSplitTextFileInput` zum Lesen eines Dateiabschnitts (Startposition + Länge in Bytes).
- Liest nur den konfigurierten Bereich und korrigiert Start- und Endposition auf Zeilengrenzen.
- Thread-Sicherheit ist nicht erforderlich, da pro Instanz genau ein Thread liest.

---

### 4.3 `MWMergingReader`

**Paket:** `mw.mapreduce.reader`

**Zweck:**  
Zusammenführen mehrerer vorsortierter Textdateien in einen global sortierten Strom von `MWPair<String,String>`.

**Eingabe:**

- Mehrere Dateien, jeweils:
  - gegliedert in Zeilen,
  - mit tab-separierten Key/Value-Paaren,
  - sortiert nach einem Key-Vergleichskriterium.

**Ausgabe:**

- Ein Reader, der die Vereinigungsmenge aller Datensätze liefert,
- global sortiert nach einem konfigurierbaren `Comparator<String>` (oder vergleichbar).

**Anforderungen:**

- Das Sortierkriterium ist konfigurierbar (z. B. via Konstruktor-Argument).
- Es ist eine effiziente Merge-Strategie zu verwenden (z. B. k-Wege-Merge mit Prioritätswarteschlange).
- Die Datensätze werden über die `MWReader<MWPair<String,String>>`-Schnittstelle geliefert.
- Die Eingabedateien werden nicht verändert.

---

### 4.4 `MWContext<VALUETYPE>`

**Paket:** `mw.mapreduce.core`

**Zweck:**  
Abstrakter Kontext für Map- und Reduce-Tasks zur Kapselung von Input-Reader und Output-Lifecycle.

**Signatur:**
```java
public interface MWContext<VALUETYPE> {
    // Input
    MWReader<MWPair<String, VALUETYPE>> getReader();

    // Output
    void write(String key, String value) throws IOException;
    void outputComplete() throws IOException;
}
```

**Semantik:**

- `getReader()`  
  Gibt einen Reader auf die Eingabedaten des aktuellen Tasks zurück.
- `write(key, value)`  
  Registriert ein Ergebnis-Key/Value-Paar für den aktuellen Task.
- `outputComplete()`  
  Signalisiert das Ende aller Outputs dieses Tasks (Flushing, Schließen von Dateien etc.).

---

### 4.5 `MWMapContext`

**Paket:** `mw.mapreduce.core`

**Zweck:**  
Kontext für einen Map-Task mit Verantwortung für Partitionierung, Sortierung und Zwischenergebnis-Dateien.

**Anforderungen:**

- Implementiert `MWContext<String>`.
- Nimmt einen `Comparator<String>` im Konstruktor entgegen, der die Sortierung der Keys festlegt.
- Partitioniert den Output nach Ziel-Reducer:
  - Jeder `(key, value)`-Output wird anhand des Schlüssels einem Reducer-Index zugeordnet.
  - Pro Kombination (Map-Task-ID, Reduce-Task-ID) entsteht genau eine Zwischenergebnisdatei.
- Stellt sicher, dass der Inhalt jeder Zwischenergebnisdatei nach Key sortiert ist:
  - Entweder durch Sammeln und anschließendes Sortieren bei `outputComplete()`, oder
  - durch eine sortierte Datenstruktur und sequentielles Ausschreiben bei `outputComplete()`.
- `outputComplete()`:
  - Schreibt alle Puffer in die jeweiligen Zwischendateien und
  - schließt alle zugehörigen Streams.

**Dateinamen-Konvention (qualitativ):**

- Dateien erhalten das übergebene `tmpprefix` plus eindeutige Indizes (z. B. Mapper-Index, Reducer-Index).
- Das konkrete Format ist frei, muss aber eindeutig und rekonstruierbar sein (z. B. durch `MWMapReduce`).

---

### 4.6 `MWReduceContext`

**Paket:** `mw.mapreduce.core`

**Zweck:**  
Kontext für einen Reduce-Task, der finale Ergebnisse direkt in eine Ergebnisdatei schreibt.

**Anforderungen:**

- Implementiert `MWContext<String>`.
- `getReader()`:
  - Liefert einen Reader, der dem Reducer die gruppierten oder gruppierbaren Schlüssel-Wert-Paare bereitstellt (typischerweise via `MWMergingReader` + `MWReduceReader`).
- `write(key, value)`:
  - Schreibt das Key/Value-Paar direkt in eine finale Ergebnisdatei (kein weiteres Partitionieren).
- `outputComplete()`:
  - Schließt die Ergebnisdatei und stellt sicher, dass alle Daten persistiert sind.

---

### 4.7 `MWMapper`

**Paket:** `mw.mapreduce.core`

**Zweck:**  
Basisklasse für Mapper mit Standard-Durchreiche-Verhalten.

**Signatur (vereinfacht):**
```java
public class MWMapper implements Runnable {

    public void run();

    public void setContext(MWMapContext context);

    protected void map(String key, String value, MWContext<?> context) throws Exception {
        // Default: Key/Value unverändert durchreichen
    }
}
```

**Anforderungen:**

- `setContext(...)`  
  Speichert den Kontext, der im `run()` verwendet wird.
- `run()`:
  - Ruft `getReader()` auf dem Context auf.
  - Iteriert über alle `MWPair<String,String>` aus dem Reader.
  - Für jedes Paar: `map(key, value, context)` aufrufen.
  - Nach Abschluss: `context.outputComplete()` aufrufen.
- Standardimplementierung von `map(...)`:
  - Schreibt die Eingabepaare unverändert in den Kontext (`context.write(key, value)`).
- Subklassen überschreiben `map(...)`, nicht `run()`.

---

### 4.8 `MWReducer`

**Paket:** `mw.mapreduce.core`

**Zweck:**  
Basisklasse für Reducer mit Standard-Durchreiche-Verhalten.

**Signatur (vereinfacht):**
```java
public class MWReducer implements Runnable {

    public void run();

    public void setContext(MWReduceContext context);

    protected void reduce(String key, Iterable<String> values,
                          MWContext<?> context) throws Exception {
        // Default: alle Values einzeln unter gleichem Key ausgeben
    }
}
```

**Anforderungen:**

- `setContext(...)`  
  Speichert den zugehörigen Reduce-Kontext.
- `run()`:
  - Ruft `getReader()` auf, typischerweise ein `MWReader<MWPair<String, Iterable<String>>>` (über `MWReduceReader`).
  - Iteriert über alle Keys mit Value-Iterables.
  - Für jeden Key: `reduce(key, values, context)` aufrufen.
  - Nach Abschluss: `context.outputComplete()` aufrufen.
- Standardimplementierung von `reduce(...)`:
  - Gibt alle `(key, value)` für jedes Element in `values` unverändert aus.
- Subklassen überschreiben `reduce(...)`, nicht `run()`.

---

### 4.9 `MWJob`

**Paket:** `mw.mapreduce.core`

**Zweck:**  
Abstrakte Job-Factory, die beschreibt, wie Mapper, Reducer, Input-Reader und Comparator erzeugt werden.

**Signatur (vereinfacht):**
```java
public class MWJob {

    public MWMapper createMapper(/* ggf. Parameter */);

    public MWReducer createReducer(/* ggf. Parameter */);

    public MWReader<MWPair<String, String>> createInputReader(/* ggf. Parameter */)
        throws Exception;

    public java.util.Comparator<String> getComparator();
}
```

**Anforderungen:**

- Default-Implementierungen existieren und sind lauffähig:
  - Falls Methoden nicht überschrieben werden, soll der Job einen generischen Standard-MR-Lauf ermöglichen.
- Konkrete Anwendungen:
  - Überschreiben typischerweise `createMapper()`, `createReducer()`, `createInputReader()`, `getComparator()` gemäß ihrer Semantik.
- `getComparator()`:
  - Legt die Sortierung der Schlüssel fest (z. B. numerisch absteigend, lexikografisch).

---

### 4.10 `MWMapReduce`

**Paket:** `mw.mapreduce`

**Zweck:**  
Zentrale Steuerkomponente und CLI-Einstiegspunkt für das Framework.

**Aufruf:**
```bash
java -cp <classpath> mw.mapreduce.MWMapReduce <app> <infile> <tmpprefix> <outprefix>
```

**Parameter:**

- `<app>`  
  Kennung der auszuführenden Anwendung, z. B. `friendsort`, `friendextract`, `friendcount`.  
  Wird zur Bestimmung der Job-Factory-Klasse verwendet (z. B. über Naming-Konvention oder Konfiguration).
- `<infile>`  
  Pfad zur Eingabedatei.
- `<tmpprefix>`  
  Pfadpräfix für Zwischendateien (Map-Outputs).
- `<outprefix>`  
  Pfadpräfix für Ausgabedateien (Reduce-Outputs).

**Anforderungen:**

- Konfigurierbare Anzahl von Mappern und Reducern (z. B. über Konfigurationsparameter oder Systemproperties).
- Aufteilung der Eingabedatei auf Mapper:
  - Nutzung von `MWSplitTextFileInput` mit Startposition und Länge in Bytes.
  - Sicherstellen, dass alle Mapper ungefähr gleich viel Daten verarbeiten.
- Aufruf der Map-Phase:
  - Erstellung eines `ExecutorService`.
  - Starten von N Mapper-Tasks (`MWMapper`-Instanzen) in Threads via Executor.
  - Warten, bis alle Mapper abgeschlossen sind.
- Shuffle-/Merge-Phase:
  - Identifikation der Zwischendateien pro Reducer.
  - Für jeden Reducer Erstellung eines `MWMergingReader`, der alle zugehörigen Mapper-Ausgaben zusammenführt.
  - Optionaler Einsatz von `MWReduceReader` für Gruppierung nach Keys.
- Reduce-Phase:
  - Start von M Reducer-Tasks über denselben oder einen neuen `ExecutorService`.
  - Warten auf Abschluss aller Reducer.
- Beenden:
  - Schließen aller ExecutorServices.
  - Sicherstellen, dass alle Streams und Reader geschlossen sind.

---

## 5. Anwendungen (Jobs)

Zur Ergänzung werden hier die Anforderungen an die konkreten Jobs zusammengefasst.

### 5.1 Anwendung `friendsort`

**Paket:** `mw.mapreduce.jobs.friendsort`

Zunächst wird das Ein- und Ausgabeschema definiert.

**Input:**

- Datei: z. B. `/proj/i4mw/pub/aufgabe4/num_friends.list`
- Zeilenformat:
  ```text
  <ID>	<#Freunde>
  ```

**Output:**

- Zeilenformat:
  ```text
  <#Freunde>	<ID>
  ```
- Sortierung:
  - Absteigend nach Anzahl der Freunde (`#Freunde`).
  - Bei Gleichheit kann die ID als Tie-Breaker dienen (nicht zwingend).

**Anforderungen:**

- Mapper:
  - Liest `<ID, #Freunde>` und gibt `<#Freunde, ID>` aus.
- Reducer:
  - Kann die Default-Implementierung verwenden (Identität).
- Comparator:
  - Implementiert einen Vergleich, der `#Freunde` numerisch absteigend sortiert.
- Job (`MWFriendSortJob`):
  - Stellt Mapper, Reducer, InputReader und Comparator zur Verfügung.

---

### 5.2 Anwendung `friendextract` (optional)

**Paket:** `mw.mapreduce.jobs.friendextract`

Hier werden zunächst die Datenquelle und das Ziel beschrieben.

**Input:**

- Datei: `/proj/i4mw/pub/aufgabe4/data.dump` (oder `data-small.dump` zu Testzwecken).
- Enthält HTML-Profilseiten; Details stehen in einem begleitenden `data.readme`.

**Ziel/Output:**

- Extraktion von Freundschaftsbeziehungen.
- Für jede Freundschaft zwischen Nutzer `ID_A` und `ID_B` sollen zwei Datensätze ausgegeben werden:
  ```text
  ID_A	ID_B
  ID_B	ID_A
  ```

**Spezielle Anforderung (Blockgrenzen):**

- Die Eingabedatei wird in Blöcke auf Mapper verteilt.
- Profilseiten dürfen nicht durch Blockgrenzen „zerschnitten“ werden:
  - Wenn ein Profil in einem Block beginnt, muss der Mapper dieses Profil vollständig verarbeiten, auch wenn das formale Blockende erreicht ist.
  - Hierfür ist ein anwendungsspezifischer Reader (auf Basis von `MWSplitTextFileInput` und `forceReadLine()`) zu implementieren.

**Anforderungen:**

- Job:
  - Enthält einen Reader, der Profilgrenzen korrekt behandelt.
- Mapper:
  - Parsen der HTML-Struktur, Extraktion von Nutzer-ID und Freundschafts-IDs gemäß `data.readme`.
  - Ausgabe der Freundschaftspaare in beiden Richtungen.
- Reducer:
  - Optional (z. B. zur Konsolidierung) oder Default-Durchreiche.

---

### 5.3 Anwendung `friendcount`

**Paket:** `mw.mapreduce.jobs.friendcount`

Auch hier wird zunächst das Datenformat der Eingabe erläutert.

**Input:**

- Datei: `/proj/i4mw/pub/aufgabe4/friends.list`
- Besteht aus:
  - Ergebnissen von `friendextract` (Freundschaftspaare), plus
  - Namensdatensätzen.

**Formate:**

- Freundschaftseintrag:
  ```text
  <ID>	<ID_Friend>
  ```
- Namenseintrag:
  ```text
  <ID>	|<Name>
  ```
  Das Pipe-Zeichen `|` markiert einen Namensdatensatz.

**Ziel/Output:**

- Für jeden Nutzer:
  ```text
  <Name>	<#Freunde>
  ```
- Sortierung nach Namen ist nicht erforderlich.

**Anforderungen:**

- Mapper:
  - Muss Freundschafts- und Namenseinträge unterscheiden (anhand des `|`-Zeichens im Value).
  - Typisches Vorgehen:
    - Für Freundschaftseinträge: Key = ID, Value = z. B. "F:<FriendID>".
    - Für Namenseinträge: Key = ID, Value = z. B. "N:<Name>".
- Reducer:
  - Aggregiert alle Values pro ID.
  - Bestimmt Name (`N:`) und Freundeszählung (`F:`).
  - Gibt genau einen Output-Datensatz pro Nutzer aus: `<Name>	<#Freunde>`.
  - Das Trennzeichen `|` darf in der Ausgabe nicht vorkommen.
- Job (`MWFriendCountJob`):
  - Stellt den passenden Mapper, Reducer und InputReader zur Verfügung.

---

## 6. Nichtfunktionale Anforderungen

Zum Abschluss werden einige übergreifende Qualitätsanforderungen benannt.

- **Performance und Parallelität**
  - Nutzung von `ExecutorService` für Thread-Management.
  - Sinnvolle Aufteilung der Eingabedaten, um möglichst gleichmäßige Last auf Mapper/Reducer zu erzielen.

- **Ressourcenmanagement**
  - Alle Reader, Writer, Streams und ExecutorServices müssen sauber geschlossen/beendet werden.
  - Fehlerfälle dürfen nicht zu Resource-Leaks führen.

- **Modularität**
  - Strikte Trennung von Framework (core, reader, mapreduce) und Anwendungen (jobs.*).
  - Anwendungen erweitern Basisklassen, anstatt diese zu verändern.

- **Robustheit**
  - Sinnvolles Exception-Handling (insbesondere bei I/O).
  - Fehler in einzelnen Worker-Threads sollen das Gesamtsystem nicht in einen inkonsistenten Zustand bringen.

---

## 7. Abgabeumfang (informativ)

Abschließend wird kurz umrissen, welche Artefakte im Rahmen der Übung entstehen sollen.

- Vollständig implementiertes MapReduce-Framework:
  - `mw.mapreduce.reader`: `MWKeyValueReader`, `MWMergingReader`.
  - `mw.mapreduce.core`: `MWContext`, `MWMapContext`, `MWReduceContext`, `MWMapper`, `MWReducer`, `MWJob`.
  - `mw.mapreduce`: `MWMapReduce`.
- Konkrete Anwendungen:
  - `mw.mapreduce.jobs.friendsort` inkl. `MWFriendSortJob`.
  - `mw.mapreduce.jobs.friendcount` inkl. `MWFriendCountJob`.
  - Optional: `mw.mapreduce.jobs.friendextract` inkl. `MWFriendExtractJob`.

Dieses Dokument beschreibt damit vollständig und in einem einzigen Artefakt, was im Rahmen der Übung implementiert werden soll.
