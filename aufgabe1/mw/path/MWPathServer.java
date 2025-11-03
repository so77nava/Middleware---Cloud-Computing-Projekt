package mw.path;

import java.net.URI;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

import org.glassfish.grizzly.http.server.HttpServer;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;

import mw.client.MWRegistryClient;
import mw.client.MWWebServiceClient;
import mw.client.MWWebServiceException;

/**
 * MWPathServer
 *
 * Aufgabe 1.2.1:
 *  - Implementiert den Path-Web-Service unter /path/{startID}/{endID}
 *  - Berechnet den kürzesten Pfad über Freundschaftsgraph (Facebook-Service)
 *  - Veröffentlicht die Adresse automatisch in der Registry
 */
@Path("/path")
@Produces(MediaType.APPLICATION_JSON)
public class MWPathServer {

    // -------------------------------
    // KONFIGURATION
    // -------------------------------
    private static final String GROUP = "gruppe8";  
    private static final String BASE_URI = "http://localhost:18081"; 

    // Facebook-Web-Service-Client 
    private final MWWebServiceClient facebookClient = new MWWebServiceClient("i4");


    public MWPathServer() {}

    // -------------------------------
    // REST-ENDPUNKT
    // -------------------------------
    @GET
    @Path("/{startID}/{endID}")
    public Response getPath(@PathParam("startID") String startID,
                            @PathParam("endID") String endID) {
        if (startID == null || startID.isBlank() || endID == null || endID.isBlank()) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(new MWPath(new String[0], 0, 0))
                    .build();
        }

        try {
            // 1) Freundesgraph schrittweise aufbauen
            ExpansionResult exp = expandUntilMeet(startID, endID);

            // 2) Teilgraph filtern
            Map<String, Collection<String>> friendships = filterToUnion(exp.graph, exp.union);

            // 3) Kürzesten Pfad berechnen (mit Dijkstra)
            String[] path = MWDijkstra.getShortestPath(startID, endID, friendships);

            // 4) Ergebnis-Objekt bauen
            MWPath result = new MWPath(path, exp.union.size(), exp.numberOfCalls);
            return Response.ok(result).build();

        } catch (IllegalArgumentException iae) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(new MWPath(new String[0], 0, 0)).build();
        } catch (MWWebServiceException wse) {
            return Response.status(Response.Status.BAD_GATEWAY)
                    .entity(new MWPath(new String[0], 0, 0)).build();
        } catch (Exception e) {
            e.printStackTrace();
            return Response.serverError()
                    .entity(new MWPath(new String[0], 0, 0)).build();
        }
    }

    // -------------------------------
    // HILFSMETHODEN
    // -------------------------------

    private static class ExpansionResult {
        final Map<String, Collection<String>> graph;
        final Set<String> union;
        final int numberOfCalls;
        ExpansionResult(Map<String, Collection<String>> g, Set<String> u, int c) {
            this.graph = g; this.union = u; this.numberOfCalls = c;
        }
    }

    /**
     * Bidirektionale BFS-Erweiterung der Freundeskreise.
     */
    private ExpansionResult expandUntilMeet(String startID, String endID) throws MWWebServiceException {
        Set<String> visitedStart = new HashSet<>();
        Set<String> visitedEnd   = new HashSet<>();
        visitedStart.add(startID);
        visitedEnd.add(endID);

        Set<String> frontierStart = new HashSet<>(Set.of(startID));
        Set<String> frontierEnd   = new HashSet<>(Set.of(endID));

        Map<String, Collection<String>> graph = new HashMap<>();
        int calls = 0;
        final int MAX_LAYERS = 20;

        for (int layer = 1; layer <= MAX_LAYERS; layer++) {
            // --- Startseite ---
            Set<String> nextStart = new HashSet<>();
            for (String id : frontierStart) {
                String[] friends = safeGetFriends(id);
                calls++;
                graph.computeIfAbsent(id, k -> new HashSet<>()).addAll(Arrays.asList(friends));
                for (String f : friends) if (visitedStart.add(f)) nextStart.add(f);
            }
            if (!Collections.disjoint(nextStart, visitedEnd)) {
                Set<String> union = new HashSet<>(visitedStart);
                union.addAll(visitedEnd);
                return new ExpansionResult(graph, union, calls);
            }
            frontierStart = nextStart;

            // --- Endseite ---
            Set<String> nextEnd = new HashSet<>();
            for (String id : frontierEnd) {
                String[] friends = safeGetFriends(id);
                calls++;
                graph.computeIfAbsent(id, k -> new HashSet<>()).addAll(Arrays.asList(friends));
                for (String f : friends) if (visitedEnd.add(f)) nextEnd.add(f);
            }
            if (!Collections.disjoint(nextEnd, visitedStart)) {
                Set<String> union = new HashSet<>(visitedStart);
                union.addAll(visitedEnd);
                return new ExpansionResult(graph, union, calls);
            }
            frontierEnd = nextEnd;
        }
        return new ExpansionResult(graph, new HashSet<>(), calls);
    }

    private String[] safeGetFriends(String id) throws MWWebServiceException {
        try {
            return facebookClient.getFriends(id);
        } catch (MWWebServiceException wse) {
            return new String[0]; // bei Fehler: leere Liste
        }
    }

    private Map<String, Collection<String>> filterToUnion(Map<String, Collection<String>> g, Set<String> union) {
        Map<String, Collection<String>> out = new HashMap<>();
        for (String id : union) {
            Collection<String> neigh = g.getOrDefault(id, Collections.emptyList());
            List<String> filtered = new ArrayList<>();
            for (String f : neigh) if (union.contains(f)) filtered.add(f);
            if (!filtered.isEmpty()) out.put(id, filtered);
        }
        return out;
    }

    /**
     * Registrierung des Path-Dienstes in der Registry.
     */
    public static void publishAddress(String group, String baseUrl) {
        try {
            String url = baseUrl;
            if (url.contains("0.0.0.0")) {
                url = url.replace("0.0.0.0", "localhost");
            }
            if (!url.endsWith("/path")) {
                url = url + "/path";
            }
            MWRegistryClient reg = new MWRegistryClient();
            try { reg.createService(group, "path"); } catch (Exception ignore) {}
        reg.putValue(group, "path", "address", url);
        System.out.println("[Path] Published path service address for " + group + ": " + url);
    } catch (MWWebServiceException wse) {
        System.err.println("[Path] WARN: could not publish address to registry: " + wse.getMessage());
    } catch (Exception e) {
        System.err.println("[Path] WARN: could not publish address to registry: " + e.getMessage());
    }
    }

    // -------------------------------
    // MAIN-METHODE
    // -------------------------------
    public static void main(String[] args) throws Exception {
        ResourceConfig rc = new ResourceConfig().packages("mw.path");
        HttpServer server = GrizzlyHttpServerFactory.createHttpServer(URI.create(BASE_URI), rc);

        System.out.println("MWPathServer läuft unter " + BASE_URI + "/path/{startID}/{endID}");
        publishAddress(GROUP, BASE_URI + "/path");

        System.out.println("Beenden mit ENTER ...");
        System.in.read();
        server.shutdownNow();
    }
}
