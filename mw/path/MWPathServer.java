package mw.path;

import mw.client.MWWebServiceClient;
import mw.client.MWWebServiceException;

import java.net.URI;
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

	@GET
	@Path("{startID}/{endID}")
	public Response getPath(@PathParam("startID") String startID, @PathParam("endID") String endID, @QueryParam("batching") Boolean batching) {
		if (batching == null) batching = false;
		MWPath path;
		try {
			path = collectPath(startID, endID, batching);
		} catch (MWWebServiceException e) {
			System.out.println("Web service error: " + e.getMessage());
			return Response.serverError().build();
		} catch (Exception e) {
			e.printStackTrace();
			System.out.println("Web service error: " + e.getMessage());
			return Response.serverError().build();
		}
		return Response.ok(path.path).build();
	}

	public static void main(String[] args) {
		URI uri = UriBuilder.fromUri("http://[::]/").port(12345).build();
		ResourceConfig config = new ResourceConfig(MWPathServer.class);
		GrizzlyHttpServerFactory.createHttpServer(uri, config);
	}
}
