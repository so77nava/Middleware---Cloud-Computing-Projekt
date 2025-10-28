package mw.client;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;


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

    
}
