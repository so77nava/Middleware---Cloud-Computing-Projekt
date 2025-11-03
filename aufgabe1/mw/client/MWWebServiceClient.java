package mw.client;

import java.util.Arrays;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;


public class MWWebServiceClient extends MWShell{

    
    private final Client http;
    private final MWRegistryClient registry; // Registry-Client, um die Adresse des Facebook-Dienstes herauszufinden
    private final String group; 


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
    private String doGetPlain(String baseUrl, String pathAndQuery) throws MWWebServiceException {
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
    private String[] doGetArray(String baseUrl, String pathAndQuery) throws MWWebServiceException {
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
            String[] arr = r.readEntity(String[].class);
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
