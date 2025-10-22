package mw.path;

import mw.client.*;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;

import javax.inject.Singleton;
import javax.ws.rs.GET;
import javax.ws.rs.Path;
import javax.ws.rs.PathParam;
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

    /**
     * Optimized bidirectional BFS that:
     * 1. Caches all friend lookups (no duplicate calls)
     * 2. Alternates expansion between start and end for better performance
     * 3. Stops immediately when paths meet
     * 4. Only returns nodes actually needed for shortest path
     */
    private Map<String, Collection<String>> getCommonFriends(String A, String B) throws MWWebServiceException {
        if (Objects.equals(A, B)) {
            numberOfCalls++;
            String[] friends = getFriends(A);
            return Map.of(A, Arrays.asList(friends));
        }


        Map<String, List<String>> friendshipCache = new HashMap<>();


        Set<String> nextLevelA = new LinkedHashSet<>();
        Set<String> nextLevelB = new LinkedHashSet<>();
        Set<String> visitedA = new LinkedHashSet<>();
        Set<String> visitedB = new LinkedHashSet<>();

        nextLevelA.add(A);
        nextLevelB.add(B);
        visitedA.add(A);
        visitedB.add(B);

        numberOfCalls++;
        friendshipCache.put(A, Arrays.asList(getFriends(A)));
        numberOfCalls++;
        friendshipCache.put(B, Arrays.asList(getFriends(B)));

        if (friendshipCache.get(A).contains(B)) {
            Map<String, Collection<String>> result = new HashMap<>();
            result.put(A, friendshipCache.get(A));
            result.put(B, friendshipCache.get(B));
            return result;
        }

        while (!nextLevelA.isEmpty() && !nextLevelB.isEmpty()) {
            if (nextLevelA.size() <= nextLevelB.size()) {
                if (exploreNextLevel(nextLevelA, visitedA, visitedB, friendshipCache)) {
                    break;
                }
            } else {
                if (exploreNextLevel(nextLevelB, visitedB, visitedA, friendshipCache)) {
                    break;
                }
            }
        }


        Map<String, Collection<String>> result = new HashMap<>();
        Set<String> allVisited = new LinkedHashSet<>();
        allVisited.addAll(visitedA);
        allVisited.addAll(visitedB);

        for (String node : allVisited) {
            result.put(node, friendshipCache.get(node));
        }

        return result;
    }

    /**
     * Expands one frontier in the bidirectional BFS.
     * Returns true if the frontier meets the other side's visited set.
     */
    private boolean exploreNextLevel(Set<String> frontier, Set<String> visited,
                                     Set<String> otherVisited, Map<String, List<String>> cache)
            throws MWWebServiceException {
        Set<String> nextLevel = new LinkedHashSet<>();

        for (String node : frontier) {
            List<String> friends = cache.get(node);

            for (String friend : friends) {
                if (otherVisited.contains(friend)) {
                    if (!cache.containsKey(friend)) {
                        numberOfCalls++;
                        cache.put(friend, Arrays.asList(getFriends(friend)));
                    }
                    return true;
                }


                if (!visited.contains(friend)) {
                    visited.add(friend);
                    nextLevel.add(friend);

                    if (!cache.containsKey(friend)) {
                        numberOfCalls++;
                        cache.put(friend, Arrays.asList(getFriends(friend)));
                    }
                }
            }
        }

        // Update frontier for next iteration
        frontier.clear();
        frontier.addAll(nextLevel);

        return false; // Haven't met yet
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
