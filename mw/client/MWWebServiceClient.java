package mw.client;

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
	private Client client;

	private WebTarget getFacebookTarget() throws MWWebServiceException {
		if (this.facebookTarget != null) {
			return facebookTarget;
		}
		String facebook;
		try {
			MWRegistryClient registry = new MWRegistryClient();
			facebook = registry.getValue("i4", "facebook", "address");
			System.out.println(facebook);
			registry.close();
		} catch (MWWebServiceException e) {
			throw new MWWebServiceException("Error on registry query", e);
		}
		this.client = ClientBuilder.newClient();
		this.facebookTarget = this.client.target(facebook);
		return this.facebookTarget;
	}

	public void close() {
		this.client.close();
	}

	// ##########
	// # GROUPS #
	// ##########

	public String[] search(String query) throws MWWebServiceException {
		WebTarget target = getFacebookTarget().path("search").queryParam("string", query);
		System.out.println(target.getUri());
		Response resp = target.request().get();
		if (resp.getStatus() != 200) throw new MWWebServiceException(resp.getStatus() + " " + resp.getStatusInfo());
		String[] ret = resp.readEntity(String[].class);
		resp.close();
		return ret;
	}

	public String[] friends(String id) throws MWWebServiceException {
		WebTarget target = getFacebookTarget().path("friends").path(id);
		Response resp = target.request().get();
		if (resp.getStatus() != 200) throw new MWWebServiceException(resp.getStatus() + " " + resp.getStatusInfo());
		String[] ret = resp.readEntity(String[].class);
		resp.close();
		return ret;
	}

	public String getName(String id) throws MWWebServiceException {
		WebTarget target = getFacebookTarget().path("names").path(id);
		Response resp = target.request().get();
		if (resp.getStatus() != 200) throw new MWWebServiceException(resp.getStatus() + " " + resp.getStatusInfo());
		String ret = resp.readEntity(String.class);
		resp.close();
		return ret;
	}

	public String[] getNames(String[] ids) throws MWWebServiceException {
		WebTarget target = getFacebookTarget().path("names");
		Response resp = target.request().post(Entity.text(ids));
		if (resp.getStatus() != 200) throw new MWWebServiceException(resp.getStatus() + " " + resp.getStatusInfo());
		String[] ret = resp.readEntity(String[].class);
		resp.close();
		return ret;
	}

	public Map<String, ArrayList<String>> getFriends(String[] ids) throws MWWebServiceException {
		WebTarget target = getFacebookTarget().path("friends");
		Response resp = target.request().post(Entity.entity(ids, MediaType.APPLICATION_JSON));
		if (resp.getStatus() != 200) throw new MWWebServiceException(resp.getStatus() + " " + resp.getStatusInfo());
		Map<String, ArrayList<String>> ret = resp.readEntity(Map.class);
		resp.close();
		return ret;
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
		// case "path":
		// case "p":
		// 	if(args.length < 3) throw new IllegalArgumentException("Usage: path <startID> <endID>");
		// 	String[] ids3 = path(args[1], args[2]);
		// 	for(String id: ids3) System.out.println(id + " (" + getName(id) + ")");
		// 	break;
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
		MWWebServiceClient client = new MWWebServiceClient();
		client.shell();
		client.close();
	}

}
