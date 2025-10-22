package mw.path;

import mw.client.*;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;

import javax.inject.Singleton;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
import javax.ws.rs.Produces;
import javax.ws.rs.WebApplicationException;
import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriBuilder;

import java.net.URI;
import java.util.*;


@Path("/path")
public class MWPathServer {

    final private Client client;
    final private MWRegistryClient registryClient;
    final private WebTarget facebookTarget;
    private int numberOfCalls = 0;

    // No-arg constructor: initialize web service client; wrap checked exception
    public MWPathServer() {
        try {
            this.client = ClientBuilder.newClient();
            this.registryClient = new MWRegistryClient();

            String facebookAddress = registryClient.getValue("i4", "facebook", "address");
            this.facebookTarget = client.target(facebookAddress);
        } catch (MWWebServiceException e) {
            // Convert to runtime so JAX-RS can still deploy the resource
            throw new IllegalStateException("Failed to initialize MWWebServiceClient", e);
        }
    }

    private void checkResponse(Response response) throws MWWebServiceException {
        int status = response.getStatus();
        if (status >= 200 && status < 300) return;

        String message = "HTTP " + status;
        try {
            String body = response.readEntity(String.class);
            if (body != null && !body.isEmpty()) {
                message += ": " + body;
            }
        } catch (Exception e) {
            // Ignore if body cannot be read
        }
        throw new MWWebServiceException(message);
    }


    public String[] getFriends(String id) throws MWWebServiceException {
        try (Response response = facebookTarget.path("friends").path(id)
                .request(MediaType.APPLICATION_JSON)
                .get()) {
            checkResponse(response);
            return response.readEntity(String[].class);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to get friends", e);
        }
    }

    private List<String> getIntersection(List<String> friends1, List<String> friends2) {
        return friends1.stream().distinct().filter(friends2::contains).toList();
    }

    private void getReachableFromDistance(String nodeId, int distance, List<String> currentlyReachable) throws MWWebServiceException {
        if (distance == 0) {
            return;
        }
        distance--;
        // Count the call to the facebook service
        numberOfCalls++;
        String[] friends = getFriends(nodeId);
        for (String friend : friends) {
            if (!currentlyReachable.contains(friend)) {
                currentlyReachable.add(friend);
            }
            getReachableFromDistance(friend, distance, currentlyReachable); //TODO ... put it in if block
        }

    }


    private Map<String, Collection<String>> getCommonFriends(String A, String B) throws MWWebServiceException {
        if (Objects.equals(A, B)) {
            numberOfCalls++;
            return Map.of(
                    A, Arrays.asList(getFriends(B))
            );
        }
        int distance = 0;
        // start with the nodes themselves
        List<String> reachableA = new ArrayList<>(List.of(A));
        List<String> reachableB = new ArrayList<>(List.of(B));

        // Try increasing distances until we find intersection
        List<String> intersections = getIntersection(reachableA, reachableB);
        while (intersections.isEmpty()) {
            distance++;
            getReachableFromDistance(A, distance, reachableA);
            getReachableFromDistance(B, distance, reachableB);
            intersections = getIntersection(reachableA, reachableB);
        }

        // Merge reachable sets and build friendships map
        Set<String> allReachable = new LinkedHashSet<>();
        allReachable.addAll(reachableA);
        allReachable.addAll(reachableB);

        Map<String, Collection<String>> commonFriends = new HashMap<>();
        for (String friend : allReachable) {
            numberOfCalls++;
            commonFriends.put(friend, List.of(getFriends(friend)));
        }
        return commonFriends;
    }

    /**
     * Endpoint: GET /path/{startID}/{endID}
     * Produces a custom media type `application/mwpath+json` containing an MWPath object.
     */
    @Singleton
    @GET
    @Path("{startID}/{endID}")
    public Response getPath(@PathParam("startID") String startID, @PathParam("endID") String endID) {
        try {
            System.out.println("Received request for path " + startID + " " + endID);
            numberOfCalls = 0;
            Map<String, Collection<String>> friendships = getCommonFriends(startID, endID);
            int numberOfIds = friendships.size();
            System.out.println("Finished collecting common friendships");
            String[] path = MWDijkstra.getShortestPath(startID, endID, friendships);

            return Response.ok(new MWPath(path,numberOfIds,numberOfCalls)).build();
        } catch (MWWebServiceException e) {
            throw new WebApplicationException("Failed to communicate with web service: " + e.getMessage(), e, Response.Status.INTERNAL_SERVER_ERROR);
        } catch (IllegalArgumentException | NullPointerException e) {
            // Bad request from input
            throw new WebApplicationException(e.getMessage(), e, Response.Status.BAD_REQUEST);
        } catch (Exception e) {
            throw new WebApplicationException("Internal server error: " + e.getMessage(), e, Response.Status.INTERNAL_SERVER_ERROR);
        }
    }

    public static void main(String[] args){
        URI uri= UriBuilder.fromUri("http://[::]/").port(12345).build();
        ResourceConfig config = new ResourceConfig(MWPathServer.class);
        GrizzlyHttpServerFactory.createHttpServer(uri,config);
    }

}
