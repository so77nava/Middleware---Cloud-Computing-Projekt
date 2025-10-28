package mw.client;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;


public class MWWebServiceClient {

    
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
        if (string == null || string.isBlank()) {
            throw new IllegalArgumentException("Suchstring darf nicht leer sein");
        }

        String baseUrl = getFacebookBaseUrl();
        String encoded = URLEncoder.encode(string, StandardCharsets.UTF_8);

        String path = "/facebook/search?string=" + encoded;
        return doGetArray(baseUrl, path);
    }

    /**
     * API:
     *   GET /facebook/names/{id}
     *   Returns: String
     */
    public String getName(String id) throws MWWebServiceException {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id darf nicht leer sein");
        }

        String baseUrl = getFacebookBaseUrl();
        String encodedId = URLEncoder.encode(id, StandardCharsets.UTF_8);

        String path = "/facebook/names/" + encodedId;
        return doGetPlain(baseUrl, path);
    }

    /**
     * API:
     *   GET /facebook/friends/{id}
     *   Returns: String[]
     */
    public String[] getFriends(String id) throws MWWebServiceException {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id darf nicht leer sein");
        }

        String baseUrl = getFacebookBaseUrl();
        String encodedId = URLEncoder.encode(id, StandardCharsets.UTF_8);

        String path = "/facebook/friends/" + encodedId;
        return doGetArray(baseUrl, path);
    }

    
}
