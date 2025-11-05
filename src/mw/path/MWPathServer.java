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

//    private ArrayList<String> extendOneEdge(MWWebServiceClient client, HashMap<String, Collection<String>> set, ArrayList<String> front, boolean batching) throws MWWebServiceException {
//        ArrayList<String> ret = new ArrayList<>();
//        if (batching) {
//            var arr = front.toArray(new String[0]);
//            Map<String, HashSet<String>> friendmap = getFriendsBatch(arr);
//            set.putAll(friendmap);
//            for (HashSet<String> i : friendmap.values()) {
//                ret.addAll(i);
//            }
//        } else {
//            for (String s : front) {
//                var friends = getFriends(s);
//                set.put(s, Arrays.asList(friends));
//                ret.addAll(Arrays.asList(friends));
//            }
//        }
//        return ret;
//    }

//    private MWPath collectPath(String startId, String endId, boolean batching) throws MWWebServiceException {
//        MWWebServiceClient client = new MWWebServiceClient();
//        HashMap<String, Collection<String>> startFriends = new HashMap<>();
//        HashMap<String, Collection<String>> endFriends = new HashMap<>();
//        HashMap<String, Collection<String>> friendships = null;
//
//        ArrayList<String> frontStart = new ArrayList<>();
//        frontStart.add(startId);
//        ArrayList<String> frontEnd = new ArrayList<>();
//        frontEnd.add(endId);
//        int i;
//        for(i = 1; true; i++) {
//            frontStart = extendOneEdge(client, startFriends, frontStart, batching);
//            frontEnd = extendOneEdge(client, endFriends, frontEnd, batching);
//            if (frontStart.isEmpty() && frontEnd.isEmpty()) return null;
//            HashSet<String> copy = new HashSet<>(startFriends.keySet());
//            copy.retainAll(endFriends.keySet());
//            if (!copy.isEmpty()) {
//                startFriends.putAll(endFriends);
//                friendships = startFriends;
//                break;
//            }
//        }
//        String[] path = MWDijkstra.getShortestPath(startId, endId, friendships);
//        return new MWPath(path, friendships.size(), i*2);
//    }

    private MWPath collectPathOptimized(String startId, String endId,Boolean batching) throws MWWebServiceException {
        HashMap<String, Collection<String>> friendships = new HashMap<>();

        HashSet<String> frontStart = new HashSet<>();
        frontStart.add(startId);
        HashSet<String> frontEnd = new HashSet<>();
        frontEnd.add(endId);
        for(; true;) {
            // Setup argument list for API call
            ArrayList<String> combinedFront = new ArrayList<>(frontStart);
            combinedFront.addAll(frontEnd);
            String[] arr = combinedFront.toArray(new String[0]);
            Map<String, HashSet<String>> friendmap = new HashMap<>();
            if(batching){
                numberOfCalls++;
                friendmap = getFriendsBatch(arr);
            }else{
                for(String id : arr) {
                    numberOfCalls++;
                    String[] friends = getFriends(id);
                    friendmap.put(id, new HashSet<>(Arrays.asList(friends)));
                }
            }

            HashSet<String> newFrontStart = new HashSet<>();
            HashSet<String> newFrontEnd = new HashSet<>();
            for(Map.Entry<String, HashSet<String>> entry : friendmap.entrySet()) {
                String key = entry.getKey();
                HashSet<String> value = entry.getValue();

                // If we already had this node, skip it to avoid loops
                if (friendships.putIfAbsent(key, value) == null) {
                    // Add new friend to respective front
                    if (frontStart.contains(key)) {
                        newFrontStart.addAll(value);
                    } else if (frontEnd.contains(key)) {
                        newFrontEnd.addAll(value);
                    } else {
                        System.out.println("UNEXPECTED key!");
                    }
                }
            }
            frontStart = newFrontStart;
            frontEnd = newFrontEnd;

            if (frontStart.isEmpty() && frontEnd.isEmpty()) return null;

            HashSet<String> copy = new HashSet<>(frontStart);
            copy.retainAll(frontEnd);
            if (!copy.isEmpty()) {
                break;
            }
        }
        String[] path = MWDijkstra.getShortestPath(startId, endId, friendships);
        return new MWPath(path, friendships.size(), numberOfCalls);
    }



    @Singleton
    @GET
    @Path("{startID}/{endID}")
    public Response getPath(@PathParam("startID") String startID,
                           @PathParam("endID") String endID,
                           @QueryParam("batching") @DefaultValue("true") boolean batching) {
        try {
            numberOfCalls = 0;
            MWPath path = collectPathOptimized(startID, endID,batching);
            return Response.ok(path).build();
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
