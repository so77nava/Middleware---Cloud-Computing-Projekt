package mw.client;

import mw.path.MWPath;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

public class MWWebServiceClient extends MWShell {

	private WebTarget facebookTarget = null;
	private WebTarget pathTarget = null;

	public MWWebServiceClient() throws MWWebServiceException {
		try {
			MWRegistryClient registry = new MWRegistryClient();
			String facebook = registry.getValue("i4", "facebook", "address");
			String path = registry.getValue("gruppe8", "path-nick", "address");
			registry.close();
			Client client = ClientBuilder.newClient();
			this.facebookTarget = client.target(facebook);
			if (path != null) {
				this.pathTarget = client.target(path);
			} else {
				System.out.println("Path web service not found!");
			}
		} catch (MWWebServiceException e) {
			throw new MWWebServiceException("Error on registry query " + e.getMessage());
		}
	}

	public void close() {
		// this.client.close();
	}

	// ##########
	// # GROUPS #
	// ##########

	private <T> T doGetPost(WebTarget target, Entity<?> postEntity, Class<T> responseType) throws MWWebServiceException {
		var reqBuilder = target.request();
		Response resp = (postEntity == null) ? reqBuilder.get() : reqBuilder.post(postEntity);
		try {
			if (resp.getStatus() == 404) return null;
			if (resp.getStatus() != 200) {
				throw new MWWebServiceException(resp.getStatus() + " " + resp.getStatusInfo());
			}
			return resp.readEntity(responseType);
		} finally {
			resp.close();
		}
	}

	public String[] search(String query) throws MWWebServiceException {
		WebTarget target = facebookTarget.path("search").queryParam("string", query);
		return doGetPost(target, null, String[].class);
	}

	public String[] friends(String id) throws MWWebServiceException {
		WebTarget target = facebookTarget.path("friends").path(id);
		return doGetPost(target, null, String[].class);
	}

	public String getName(String id) throws MWWebServiceException {
		WebTarget target = facebookTarget.path("names").path(id);
		return doGetPost(target, null, String.class);
	}

	public String[] getNames(String[] ids) throws MWWebServiceException {
		WebTarget target = facebookTarget.path("names");
		return doGetPost(target, Entity.text(ids), String[].class);
	}

	public Map<String, ArrayList<String>> getFriends(String[] ids) throws MWWebServiceException {
		WebTarget target = facebookTarget.path("friends");
		return doGetPost(target, Entity.entity(ids, MediaType.APPLICATION_JSON), Map.class);
	}

	public MWPath getPath(String startID, String endID, Boolean batching) throws MWWebServiceException {
		WebTarget target = pathTarget.path(startID).path(endID).queryParam("batching", batching);
		return doGetPost(target, null, MWPath.class);
	}

	// #########
	// # SHELL #
	// #########

	@Override
	protected boolean processCommand(String[] args) throws MWWebServiceException {
		switch(args[0]) {
		case "help":
		case "h":
			System.out.println("The following commands are available:\n"
					+ "  help\n"
					+ "  search <string>\n"
					+ "  friends <id>\n"
					+ "  path <startID> <endID>\n"
					+ "  quit"
			);
			break;
		case "search":
		case "s":
			if(args.length < 2) throw new IllegalArgumentException("Usage: search <string>");
			String[] ids = search(args[1]);
			for(String id: ids) System.out.println(id + " (" + getName(id) + ")");
			break;
		case "friends":
		case "f":
			if(args.length < 2) throw new IllegalArgumentException("Usage: friends <id>");
			String[] ids2 = friends(args[1]);
			for(String id: ids2) System.out.println(id + " (" + getName(id) + ")");
			break;
		case "path":
		case "p":
			if(args.length < 3) throw new IllegalArgumentException("Usage: path <startID> <endID>");
			MWPath path = getPath(args[1], args[2], true);
			System.out.println(String.format("Created path using %d ids and %d calls.", path.numberOfIDs, path.numberOfCalls));
			for(String id : path.path) System.out.println(id + " (" + getName(id) + ")");
			break;
		case "exit":
		case "quit":
		case "x":
		case "q":
			return false;
		default:
			throw new IllegalArgumentException("Unknown command: " + args[0] + "\nUse \"help\" to list available commands");
		}
		return true;
	}


	// ########
	// # MAIN #
	// ########

	public static void main(String[] args) {
		try {
			MWWebServiceClient client = new MWWebServiceClient();
			client.shell();
			client.close();
		} catch (MWWebServiceException e) {
			System.out.println("Error on client init" + e.getMessage());
		}
	}

}
