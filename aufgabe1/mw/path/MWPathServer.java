package mw.path;

import mw.client.*;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;

import javax.inject.Singleton;
import javax.ws.rs.*;
import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.GenericType;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriBuilder;

import java.net.URI;
import java.util.*;


@Path("/path")
public class MWPathServer {

    final private WebTarget facebookTarget;
    private int numberOfCalls = 0;


    public MWPathServer() {
        try {
            Client client = ClientBuilder.newClient();
            MWRegistryClient registryClient = new MWRegistryClient();

            String facebookAddress = registryClient.getValue("i4", "facebook", "address");
            this.facebookTarget = client.target(facebookAddress);
        } catch (MWWebServiceException e) {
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

    public Map<String, HashSet<String>> getFriendsBatch(String[] ids) throws MWWebServiceException {
        try (Response response = facebookTarget.path("friends")
                .request(MediaType.APPLICATION_JSON)
                .post(Entity.json(ids))) {
            checkResponse(response);
            return response.readEntity(new GenericType<>() {});
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to get friends batch", e);
        }
    }


    private Map<String, Collection<String>> getCommonFriends(String A, String B, boolean useBatching) throws MWWebServiceException {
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


        while (!nextLevelA.isEmpty() && !nextLevelB.isEmpty()) {
            if (nextLevelA.size() <= nextLevelB.size()) {
                if (exploreNextLevel(nextLevelA, nextLevelB ,visitedA, visitedB, friendshipCache, useBatching)) {
                    break;
                }
            } else {
                if (exploreNextLevel(nextLevelB, nextLevelA,visitedB, visitedA, friendshipCache, useBatching)) {
                    break;
                }
            }
        }
        if(nextLevelA.isEmpty() || nextLevelB.isEmpty()){
            throw new MWWebServiceException(A + " and " + B + " are disconnected");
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


    private boolean exploreNextLevel(Set<String> nodesToProcess,Set<String> nodesToProcessOther, Set<String> visited,
                                     Set<String> otherVisited, Map<String, List<String>> cache, boolean useBatching)
            throws MWWebServiceException {
        Set<String> nextLevel = new LinkedHashSet<>();

        for (String node : nodesToProcess) {
            if(otherVisited.contains(node)) {
                return true;
            }
            visited.add(node);
        }

        if (useBatching) {
            Set<String> combinedLevels = new  HashSet<>(nodesToProcess);
            combinedLevels.addAll(nodesToProcessOther);
            numberOfCalls++;
            String[] nodeArray = combinedLevels.toArray(new String[0]);

            Map<String, HashSet<String>> friendsMap = getFriendsBatch(nodeArray);

            for(Map.Entry<String, HashSet<String>> entry : friendsMap.entrySet()) {
                if(nodesToProcess.contains(entry.getKey())) {
                    HashSet<String> friends = entry.getValue();
                    if (friends != null) {
                        List<String> friendsList = new ArrayList<>(friends);
                        cache.put(entry.getKey(), friendsList);
                        for(String friend : friends) {
                            if(!visited.contains(friend)) {
                                nextLevel.add(friend);
                            }
                        }
                    }
                }
                if(nodesToProcessOther.contains(entry.getKey())) {
                    HashSet<String> friends = entry.getValue();
                    if (friends != null) {
                        List<String> friendsList = new ArrayList<>(friends);
                        cache.put(entry.getKey(), friendsList);
                        for(String friend : friends) {
                            if(!otherVisited.contains(friend)) {
                                nodesToProcessOther.add(friend);
                            }
                        }
                    }
                }
            }
        } else {
            for(String node : nodesToProcess){
                numberOfCalls++;
                List<String> friends;
                if(cache.containsKey(node)) {
                    friends =  cache.get(node);
                }else{
                    friends = List.of(getFriends(node));
                    cache.put(node, friends);
                }
                for(String friend : friends) {
                    if(!visited.contains(friend)) {
                        nextLevel.add(friend);
                    }
                }
            }

        }

        nodesToProcess.clear();
        nodesToProcess.addAll(nextLevel);

        return false;
    }


    @Singleton
    @GET
    @Path("{startID}/{endID}")
    public Response getPath(@PathParam("startID") String startID,
                           @PathParam("endID") String endID,
                           @QueryParam("batching") @DefaultValue("true") boolean batching) {
        try {
            numberOfCalls = 0;
            Map<String, Collection<String>> friendships = getCommonFriends(startID, endID, batching);
            int numberOfIds = friendships.size();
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
