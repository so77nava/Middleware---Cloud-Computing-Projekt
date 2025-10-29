package mw.path;

import mw.client.MWRegistryClient;
import mw.client.MWWebServiceClient;
import mw.client.MWWebServiceException;

import java.net.URI;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import javax.inject.Singleton;
import javax.ws.rs.*;
import javax.ws.rs.core.Response;
import javax.ws.rs.core.UriBuilder;
import org.glassfish.jersey.grizzly2.httpserver.GrizzlyHttpServerFactory;
import org.glassfish.jersey.server.ResourceConfig;

@Singleton
@Path("path")
public class MWPathServer {

	private ArrayList<String> extendOneEdge(MWWebServiceClient client, HashMap<String, Collection<String>> set, ArrayList<String> front, boolean batching) throws MWWebServiceException {
		ArrayList<String> ret = new ArrayList<>();
		if (batching) {
			var arr = (String[]) front.toArray(new String[0]);
			Map<String, ArrayList<String>> friendmap = client.getFriends(arr);
			set.putAll(friendmap);
			for (ArrayList<String> i : friendmap.values()) {
				ret.addAll(i);
			}
		} else {
			for (String s : front) {
				var friends = client.friends(s);
				set.put(s, Arrays.asList(friends));
				ret.addAll(Arrays.asList(friends));
			}
		}
		return ret;
	}

	private MWPath collectPath(String startId, String endId, boolean batching) throws MWWebServiceException {
		MWWebServiceClient client = new MWWebServiceClient();
		HashMap<String, Collection<String>> startFriends = new HashMap<>();
		HashMap<String, Collection<String>> endFriends = new HashMap<>();
		HashMap<String, Collection<String>> friendships = null;

		ArrayList<String> frontStart = new ArrayList<>();
		frontStart.add(startId);
		ArrayList<String> frontEnd = new ArrayList<>();
		frontEnd.add(endId);
		int i;
		for(i = 1; true; i++) {
			frontStart = extendOneEdge(client, startFriends, frontStart, batching);
			frontEnd = extendOneEdge(client, endFriends, frontEnd, batching);
			if (frontStart.isEmpty() && frontEnd.isEmpty()) return null;
			HashSet<String> copy = new HashSet<>(startFriends.keySet());
			copy.retainAll(endFriends.keySet());
			if (copy.size() != 0) {
				startFriends.putAll(endFriends);
				friendships = startFriends;
				break;
			}
		}
		String[] path = MWDijkstra.getShortestPath(startId, endId, friendships);
		client.close();
		MWPath ret = new MWPath(path, friendships.size(), i*2);
		return ret;
	}

	// this does less API calls
	private MWPath collectPathOptimized(String startId, String endId) throws MWWebServiceException {
		MWWebServiceClient client = new MWWebServiceClient();
		HashMap<String, Collection<String>> friendships = new HashMap<>();

		HashSet<String> frontStart = new HashSet<>();
		frontStart.add(startId);
		HashSet<String> frontEnd = new HashSet<>();
		frontEnd.add(endId);
		int i;
		for(i = 1; true; i++) {
			// Setup argument list for API call
			ArrayList<String> combinedFront = new ArrayList<>(frontStart);
			combinedFront.addAll(frontEnd);
			String[] arr = (String[]) combinedFront.toArray(new String[0]);

			Map<String, ArrayList<String>> friendmap = client.getFriends(arr);

			HashSet<String> newFrontStart = new HashSet<>();
			HashSet<String> newFrontEnd = new HashSet<>();
			for(Map.Entry<String, ArrayList<String>> entry : friendmap.entrySet()) {
				String key = entry.getKey();
				ArrayList<String> value = entry.getValue();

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

			// no new friends => We visited all reachable nodes, no path possible
			if (frontStart.isEmpty() && frontEnd.isEmpty()) return null;

			// check intersection of fronts, if there is one we are done
			HashSet<String> copy = new HashSet<>(frontStart);
			copy.retainAll(frontEnd);
			if (copy.size() != 0) {
				break;
			}
		}
		String[] path = MWDijkstra.getShortestPath(startId, endId, friendships);
		client.close();
		MWPath ret = new MWPath(path, friendships.size(), i);
		return ret;
	}

	@GET
	@Path("{startID}/{endID}")
	public Response getPath(@PathParam("startID") String startID, @PathParam("endID") String endID, @QueryParam("batching") Boolean batching) {
		if (batching == null) batching = false;
		MWPath path;
		try {
			long startTime = System.nanoTime(); 
			if (batching) {
				path = collectPathOptimized(startID, endID);
			} else {
				path = collectPath(startID, endID, batching);
			}
			long time = (System.nanoTime() - startTime)/1000/1000;
			System.out.println("Time (ms) used for path construction: " + time);
		} catch (MWWebServiceException e) {
			System.out.println("Web service error: " + e.getMessage());
			return Response.serverError().build();
		} catch (Exception e) {
			e.printStackTrace();
			System.out.println("Web service error: " + e.getMessage());
			return Response.serverError().build();
		}
		return Response.ok(path.toString()).build();
	}

	public static void main(String[] args) {
		URI uri = UriBuilder.fromUri("http://[::]/").port(12345).build();
		try {
			MWRegistryClient registry = new MWRegistryClient();
			String ip = InetAddress.getLocalHost().getHostAddress().toString();
			System.out.println("Server IP:" + ip);
			registry.putValue("gruppe8", "path-nick", "address", String.format("http://%s:12345/path", ip));
		} catch (UnknownHostException e)  {
			System.out.println("Failed to get server IP");
		} catch (MWWebServiceException e) {
			System.out.println("Failed to set value in registry: " + e.getMessage());
		}
		ResourceConfig config = new ResourceConfig(MWPathServer.class);
		GrizzlyHttpServerFactory.createHttpServer(uri, config);
	}
}
