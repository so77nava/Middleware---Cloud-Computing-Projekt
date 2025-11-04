package mw.client;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;


public class MWWebServiceClient extends MWShell{

    
    private final Client http;
    private final MWRegistryClient registry; // Registry-Client, um die Adresse des Facebook-Dienstes herauszufinden
    private final String group; 

    private final String myGroupForPath = "gruppe8";


    public MWWebServiceClient(String group) {
        this.http = ClientBuilder.newClient();
        this.registry = new MWRegistryClient();
        this.group = group;
    }

    // Liefert die Basis-URL des Facebook-Dienstes für unsere Gruppe.
    private String getFacebookBaseUrl() throws MWWebServiceException {
        String base = registry.getValue(group, "facebook", "address");
        if (base == null || base.isBlank()) {
            throw new MWWebServiceException(
                "Keine Facebook-Service-Adresse für Gruppe " + group + " gefunden"
            );
        }
        return base.strip();
    }

    /**
     * Interne Hilfsfunktion:
     * Führt einen GET-Request aus, erwartet text/plain und liefert String.
     */
    /*private String doGetPlain(String baseUrl, String pathAndQuery) throws MWWebServiceException {
        Response r = null;
        try {
            WebTarget t = http.target(baseUrl).path(pathAndQuery);
            r = t.request(MediaType.TEXT_PLAIN_TYPE).get();

            int status = r.getStatus();
            if (status < 200 || status >= 300) {
                String body = r.hasEntity() ? r.readEntity(String.class) : "";
                throw new MWWebServiceException(
                    "GET " + pathAndQuery + " fehlgeschlagen: HTTP " + status + " / " + body
                );
            }

            return r.readEntity(String.class);
        } finally {
            if (r != null) r.close();
        }
    }

    /**
     * Interne Hilfsfunktion:
     * Führt einen GET-Request aus, erwartet application/json und liefert String[].
     */
    /*private String[] doGetArray(String baseUrl, String pathAndQuery) throws MWWebServiceException {
        Response r = null;
        try {
            WebTarget t = http.target(baseUrl).path(pathAndQuery);
            System.out.println("DEBUG URL: " + t.getUri());
            r = t.request(MediaType.APPLICATION_JSON_TYPE).get();

            int status = r.getStatus();
            if (status < 200 || status >= 300) {
                String body = r.hasEntity() ? r.readEntity(String.class) : "";
                throw new MWWebServiceException(
                    "GET " + pathAndQuery + " fehlgeschlagen: HTTP " + status + " / " + body
                );
            }

            String[] arr = r.readEntity(String[].class);
            return (arr != null) ? arr : new String[0];
        } finally {
            if (r != null) r.close();
        }
    }*/

    // Liefert die Basis-URL des Path-Servers
    private String getPathBaseUrl() throws MWWebServiceException {
        String base = registry.getValue(myGroupForPath, "path", "address"); // z.B. http://localhost:18081/path
        if (base == null || base.isBlank()) {
            throw new MWWebServiceException("Keine path/address für Gruppe " + myGroupForPath + " gefunden");
        }
        return base.strip();
    }

    // Holt JSON vom Path-Server: GET {pathBase}/{startID}/{endID}
    private String fetchPathJson(String startId, String endId) throws MWWebServiceException {
        String base = getPathBaseUrl(); // endet bereits auf /path
        Response r = null;
        try {
            WebTarget t = http.target(base).path(startId).path(endId);
            System.out.println("Path URL: " + t.getUri());
            r = t.request(MediaType.APPLICATION_JSON_TYPE).get();
            int s = r.getStatus();
            String body = r.hasEntity() ? r.readEntity(String.class) : "";
            if (s < 200 || s >= 300) {
                throw new MWWebServiceException("Path-Request fehlgeschlagen: HTTP " + s + " / " + body);
            }
            return body;
        } finally {
            if (r != null) r.close();
        }
    }

    // Extrahiert das String[] 'path' aus der JSON-Antwort
    private String[] parsePathIds(String json) {
        if (json == null || json.isEmpty()) return new String[0];

        // 1) Abschnitt des path-Arrays isolieren: ..."path":[ ... ]...
        int key = json.indexOf("\"path\"");
        if (key < 0) return new String[0];
        int lb = json.indexOf('[', key);
        int rb = (lb >= 0) ? json.indexOf(']', lb) : -1;
        if (lb < 0 || rb < 0) return new String[0];
        String array = json.substring(lb + 1, rb);

        // 2) Alle JSON-Strings aus der Array-Section ziehen (zwischen doppelten Anführungszeichen)
        ArrayList<String> ids = new ArrayList<>();
        Matcher m = Pattern.compile("\"([^\"]*)\"").matcher(array);
        while (m.find()) {
            ids.add(m.group(1));
        }
        return ids.toArray(new String[0]);
    }

    // (Optional) Statistiken lesen – hilfreich für Ausgabe, aber nicht zwingend
    private int parseIntField(String json, String field) {
        if (json == null) return 0;
        Matcher m = Pattern.compile("\"" + Pattern.quote(field) + "\"\\s*:\\s*(\\d+)").matcher(json);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /**
     * API:
     *   GET /facebook/search?string=<string>
     *   Returns: String[]
     */
    public String[] search(String string) throws MWWebServiceException {
        if (string == null || string.isBlank())
            throw new IllegalArgumentException("Suchstring darf nicht leer sein");
    
        String base = getFacebookBaseUrl(); 
        Response r = null;
        try {
            WebTarget t = http.target(base)
                              .path("search")              
                              .queryParam("string", string); 
    
            r = t.request(MediaType.APPLICATION_JSON_TYPE).get();
            int s = r.getStatus();
            if (s < 200 || s >= 300) {
                String body = r.hasEntity() ? r.readEntity(String.class) : "";
                throw new MWWebServiceException("GET /search?string=" + string
                        + " fehlgeschlagen: HTTP " + s + " / " + body);
            }
            String[] arr = r.readEntity(String[].class); //Bei Erfolg wird der JSON-Body als String[] zurückgegeben
            return (arr != null) ? arr : new String[0];
        } finally {
            if (r != null) r.close();
        }
    }
    

    /**
     * API:
     *   GET /facebook/names/{id}
     *   Returns: String
     */
    public String getName(String id) throws MWWebServiceException {
        if (id == null || id.isBlank())
            throw new IllegalArgumentException("id darf nicht leer sein");
    
        String base = getFacebookBaseUrl();
        Response r = null;
        try {
            WebTarget t = http.target(base)
                              .path("names")
                              .path(id); // path() encodiert selbst
            r = t.request(MediaType.TEXT_PLAIN_TYPE).get();
            int s = r.getStatus();
            if (s < 200 || s >= 300) {
                String body = r.hasEntity() ? r.readEntity(String.class) : "";
                throw new MWWebServiceException("GET /names/" + id
                        + " fehlgeschlagen: HTTP " + s + " / " + body);
            }
            return r.readEntity(String.class);
        } finally {
            if (r != null) r.close();
        }
    }
    

    /**
     * API:
     *   GET /facebook/friends/{id}
     *   Returns: String[]
     */
    public String[] getFriends(String id) throws MWWebServiceException {
        if (id == null || id.isBlank())
            throw new IllegalArgumentException("id darf nicht leer sein");
    
        String base = getFacebookBaseUrl();
        Response r = null;
        try {
            WebTarget t = http.target(base)
                              .path("friends")
                              .path(id);
            r = t.request(MediaType.APPLICATION_JSON_TYPE).get();
            int s = r.getStatus();
            if (s < 200 || s >= 300) {
                String body = r.hasEntity() ? r.readEntity(String.class) : "";
                throw new MWWebServiceException("GET /friends/" + id
                        + " fehlgeschlagen: HTTP " + s + " / " + body);
            }
            String[] arr = r.readEntity(String[].class);
            return (arr != null) ? arr : new String[0];
        } finally {
            if (r != null) r.close();
        }
    }
    

    @Override
    protected boolean processCommand(String[] args) throws MWWebServiceException {
        switch (args[0]) {

        case "help":
        case "h":
            System.out.println("Available commands:\n"
                + "  help\n"
                + "  search <string>\n"
                + "  friends <id>\n"
                + "  quit"
            );
            break;

        case "search":
            if (args.length < 2)
                throw new IllegalArgumentException("Usage: search <string>");
            String query = String.join(" ", Arrays.copyOfRange(args, 1, args.length));

            System.out.println("Suche nach IDs mit Namen, die \"" + query + "\" enthalten...");
            String[] ids = search(query);
            for (String id : ids) {
                try {
                    String name = getName(id);
                    System.out.println(id + " → " + name);
                } catch (MWWebServiceException e) {
                    System.out.println(id + " → [Name nicht gefunden]");
                }
            }
            System.out.println("Gefundene IDs: " + ids.length);
            break;

        case "friends":
            if (args.length < 2)
                throw new IllegalArgumentException("Usage: friends <id>");
            String id = args[1];

            System.out.println("Freunde von ID " + id + ":");
            String[] friends = getFriends(id);
            for (String fid : friends) {
                try {
                    String fname = getName(fid);
                    System.out.println(fid + " → " + fname);
                } catch (MWWebServiceException e) {
                    System.out.println(fid + " → [Name nicht gefunden]");
                }
            }
            System.out.println("Anzahl Freunde: " + friends.length);
            break;
            case "path":
                if (args.length < 3) throw new IllegalArgumentException("Usage: path <startID> <endID>");
                String sId = args[1];
                String eId = args[2];
            
                // 1) Path-JSON holen
                String json = fetchPathJson(sId, eId);
            
                // 2) IDs aus dem JSON-String extrahieren
                String[] pathIds = parsePathIds(json);
                int numIds   = parseIntField(json, "numberOfIDs");
                int numCalls = parseIntField(json, "numberOfCalls");
            
                // 3) Hübsch ausgeben: ID → Name (Name via Facebook getName())
                if (pathIds.length == 0) {
                    System.out.println("[kein Pfad gefunden]");
                } else {
                    System.out.println("Shortest path:");
                    for (String pid : pathIds) {
                        try {
                            String name = getName(pid);
                            System.out.println(pid + " → " + name);
                        } catch (MWWebServiceException ex) {
                            System.out.println(pid + " → [Name nicht verfügbar]");
                        }
                    }
                }
                // 4) Statistiken ausgeben
                System.out.println(String.format("number-of-ids: %d \nnumber-of-calls: %d", numIds, numCalls));
                break;

        case "quit":
        case "exit":
        case "x":
        case "q":
            return false;

        default:
            throw new IllegalArgumentException(
                "Unknown command: " + args[0] + "\nUse \"help\" to list commands");
        }

        return true;
    }

    public static void main(String[] args) {
        MWWebServiceClient ws = new MWWebServiceClient("i4");
        ws.shell();
    }

    
}
