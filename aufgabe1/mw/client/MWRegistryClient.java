package mw.client;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.WebTarget;


import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.Response;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.List;
import java.util.concurrent.Future;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class MWRegistryClient extends MWShell {

	private static final String RESET = "\u001B[0m";
	private static final String BOLD = "\u001B[1m";
	private static final String GREEN = "\u001B[32m";
	private static final String BLUE = "\u001B[34m";
	private static final String CYAN = "\u001B[36m";
	private static final String YELLOW = "\u001B[33m";
	private static final String GRAY = "\u001B[90m";
	private final int TIME_OUT = 120;

	private final WebTarget registryTarget;
	private final String authHeader;

	public MWRegistryClient() {
		Client client = ClientBuilder.newClient();

		String registryAddress = readRegistryAddress();
		this.registryTarget = client.target(registryAddress);

		String[] credentials = readCredentials();
		String auth = credentials[0] + ":" + credentials[1];
		this.authHeader = "Basic " + Base64.getEncoder().encodeToString(auth.getBytes());
	}

	private String readRegistryAddress() {
		try {
			java.nio.file.Path filePath = findFileInParentDirs("registry.address");
			return Files.readAllLines(filePath).get(0).trim();
		} catch (IOException e) {
			throw new RuntimeException("Failed to read registry.address", e);
		}
	}

	private String[] readCredentials() {
		try {
			java.nio.file.Path filePath = findFileInParentDirs("credentials.txt");
			String[] credentials = new String[2];
			for (String line : Files.readAllLines(filePath)) {
				if (line.startsWith("Login:")) {
					credentials[0] = line.substring(6).trim();
				} else if (line.startsWith("Password:")) {
					credentials[1] = line.substring(9).trim();
				}
			}
			return credentials;
		} catch (IOException e) {
			throw new RuntimeException("Failed to read credentials.txt", e);
		}
	}

	private java.nio.file.Path findFileInParentDirs(String fileName) {
        Path path = Paths.get("");
		java.nio.file.Path rootDir = path.toAbsolutePath();

		while (rootDir != null && !rootDir.getFileName().toString().equals("MWProject")) {
			rootDir = rootDir.getParent();
		}
		if (rootDir == null) {
			throw new RuntimeException("MWProject directory not found in path");
		}
        java.nio.file.Path filePath = getFileInDir(rootDir, fileName);
        if(filePath == null) {
            throw new RuntimeException("File " + fileName + " not found in root  directory MWProject/");
        }
        return filePath;
	}

    private java.nio.file.Path getFileInDir(java.nio.file.Path dir,String fileName) {
        java.nio.file.Path candidate = dir.resolve(fileName);
        if(Files.exists(candidate)) {
            return candidate;
        }
        List<Path> childDirectories;
        try (java.util.stream.Stream<Path> stream = Files.list(dir)) {
            childDirectories = stream.toList();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
        if(childDirectories.isEmpty()) {
            return null;
        }
        for(java.nio.file.Path child : childDirectories) {
            if(!Files.isDirectory(child)) {
                continue;
            }
            java.nio.file.Path result = getFileInDir(child, fileName);
            if(result != null ) {
                return result;
            }
        }
        return null;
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

	// ##########
	// # GROUPS #
	// ##########

	public String[] listGroups() throws MWWebServiceException {
		try {
			Future<Response> futureResponse = registryTarget.request().async().get();
			Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
			checkResponse(response);
			String[] result = response.readEntity(String[].class);
			response.close();
			return result;
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof MWWebServiceException) {
				throw (MWWebServiceException) cause;
			}
			throw new MWWebServiceException("Failed to list groups", cause != null ? cause : e);
		} catch (TimeoutException e) {
			throw new MWWebServiceException("List groups request timed out", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MWWebServiceException("List groups request interrupted", e);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to list groups", e);
		}
	}

	// ############
	// # SERVICES #
	// ############

	public String[] listServices(String group) throws MWWebServiceException {
		try {
			Future<Response> futureResponse = registryTarget.path(group).request().async().get();
			Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
			checkResponse(response);
			String[] result = response.readEntity(String[].class);
			response.close();
			return result;
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof MWWebServiceException) {
				throw (MWWebServiceException) cause;
			}
			throw new MWWebServiceException("Failed to list services", cause != null ? cause : e);
		} catch (TimeoutException e) {
			throw new MWWebServiceException("List services request timed out", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MWWebServiceException("List services request interrupted", e);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to list services", e);
		}
	}

	public void createService(String group, String service) throws MWWebServiceException {
		try {
			Future<Response> futureResponse = registryTarget.path(group).path(service)
					.request()
					.header(HttpHeaders.AUTHORIZATION, authHeader)
					.async()
					.put(Entity.text(""));
			Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
			checkResponse(response);
			response.close();
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof MWWebServiceException) {
				throw (MWWebServiceException) cause;
			}
			throw new MWWebServiceException("Failed to create service", cause != null ? cause : e);
		} catch (TimeoutException e) {
			throw new MWWebServiceException("Create service request timed out", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MWWebServiceException("Create service request interrupted", e);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to create service", e);
		}
	}

	public void deleteService(String group, String service) throws MWWebServiceException {
		try {
			Future<Response> futureResponse = registryTarget.path(group).path(service)
					.request()
					.header(HttpHeaders.AUTHORIZATION, authHeader)
					.async()
					.delete();
			Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
			checkResponse(response);
			response.close();
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof MWWebServiceException) {
				throw (MWWebServiceException) cause;
			}
			throw new MWWebServiceException("Failed to delete service", cause != null ? cause : e);
		} catch (TimeoutException e) {
			throw new MWWebServiceException("Delete service request timed out", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MWWebServiceException("Delete service request interrupted", e);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to delete service", e);
		}
	}

	// ###########
	// # ENTRIES #
	// ###########

	public String[] listKeys(String group, String service) throws MWWebServiceException {
		try {
			Future<Response> futureResponse = registryTarget.path(group).path(service)
					.request().async().get();
			Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
			checkResponse(response);
			String[] result = response.readEntity(String[].class);
			response.close();
			return result;
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof MWWebServiceException) {
				throw (MWWebServiceException) cause;
			}
			throw new MWWebServiceException("Failed to list keys", cause != null ? cause : e);
		} catch (TimeoutException e) {
			throw new MWWebServiceException("List keys request timed out", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MWWebServiceException("List keys request interrupted", e);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to list keys", e);
		}
	}

	public String getValue(String group, String service, String key) throws MWWebServiceException {
		try {
			Future<Response> futureResponse = registryTarget.path(group).path(service).path(key)
					.request().async().get();
			Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
			checkResponse(response);
			String result = response.readEntity(String.class);
			response.close();
			return result;
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof MWWebServiceException) {
				throw (MWWebServiceException) cause;
			}
			throw new MWWebServiceException("Failed to get value", cause != null ? cause : e);
		} catch (TimeoutException e) {
			throw new MWWebServiceException("Get value request timed out", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MWWebServiceException("Get value request interrupted", e);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to get value", e);
		}
	}

	public void putValue(String group, String service, String key, String value) throws MWWebServiceException {
		try {
			Future<Response> futureResponse = registryTarget.path(group).path(service).path(key)
					.request()
					.header(HttpHeaders.AUTHORIZATION, authHeader)
					.async()
					.put(Entity.text(value));
			Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
			checkResponse(response);
			response.close();
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof MWWebServiceException) {
				throw (MWWebServiceException) cause;
			}
			throw new MWWebServiceException("Failed to put value", cause != null ? cause : e);
		} catch (TimeoutException e) {
			throw new MWWebServiceException("Put value request timed out", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MWWebServiceException("Put value request interrupted", e);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to put value", e);
		}
	}

	public void deleteValue(String group, String service, String key) throws MWWebServiceException {
		try {
			Future<Response> futureResponse = registryTarget.path(group).path(service).path(key)
					.request()
					.header(HttpHeaders.AUTHORIZATION, authHeader)
					.async()
					.delete();
			Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
			checkResponse(response);
			response.close();
		} catch (ExecutionException e) {
			Throwable cause = e.getCause();
			if (cause instanceof MWWebServiceException) {
				throw (MWWebServiceException) cause;
			}
			throw new MWWebServiceException("Failed to delete value", cause != null ? cause : e);
		} catch (TimeoutException e) {
			throw new MWWebServiceException("Delete value request timed out", e);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new MWWebServiceException("Delete value request interrupted", e);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to delete value", e);
		}
	}


	// ###################
	// # PATH STATISTICS #
	// ###################

	private void printPathStatistics() throws MWWebServiceException {
		System.out.println(BOLD + "  Group  |  #IDs  | #Calls" + RESET);
		System.out.println(GRAY + "---------+--------+--------" + RESET);
		String[] groups = listGroups();
		for(String group: groups) {
			// Get ID statistics
			String numberOfIDs;
			try {
				numberOfIDs = getValue(group, "path", "number-of-ids");
			} catch(MWWebServiceException wse) {
				numberOfIDs = "";
			}

			// Get call statistics
			String numberOfCalls;
			try {
				numberOfCalls = getValue(group, "path", "number-of-calls");
			} catch(MWWebServiceException wse) {
				numberOfCalls = "";
			}

			// Print statistics
			if(numberOfIDs.isEmpty() && numberOfCalls.isEmpty()) continue;
			System.out.printf("%-8s | %6s | %6s%n", CYAN + group + RESET, numberOfIDs, numberOfCalls);
		}
	}


	// #########
	// # SHELL #
	// #########

	@Override
	protected boolean processCommand(String[] args) throws MWWebServiceException {
		switch(args[0]) {
		case "help":
		case "h":
			System.out.println(BOLD + "The following commands are available:" + RESET);
			System.out.println("  " + YELLOW + "help" + RESET + "\t\t- Show this help message");
			System.out.println("  " + YELLOW + "list-groups" + RESET + "\t- List available groups (aliases: lg)");
			System.out.println("  " + YELLOW + "list-services <group>" + RESET + "\t- List services in a group (ls)");
			System.out.println("  " + YELLOW + "create-service <group> <service>" + RESET + "\t- Create a service (cs)");
			System.out.println("  " + YELLOW + "delete-service <group> <service>" + RESET + "\t- Delete a service (ds)");
			System.out.println("  " + YELLOW + "list-keys <group> <service>" + RESET + "\t- List keys for a service (l)");
			System.out.println("  " + YELLOW + "get-value <group> <service> <key>" + RESET + "\t- Get a value (g)");
			System.out.println("  " + YELLOW + "put-value <group> <service> <key> <value>" + RESET + "\t- Put a value (p)");
			System.out.println("  " + YELLOW + "delete-value <group> <service> <key>" + RESET + "\t- Delete a value (d)");
			System.out.println("  " + YELLOW + "path-statistics" + RESET + "\t- Show stored path statistics (ps)");
			System.out.println("  " + YELLOW + "quit" + RESET + "\t\t- Exit the shell");
			break;
		case "list-groups":
		case "lg":
			String[] groups = listGroups();
			System.out.println(BOLD + "Groups:" + RESET);
			for(String group: groups) System.out.println("  " + BLUE + "- " + group + RESET);
			break;
		case "list-services":
		case "ls":
			if(args.length < 2) throw new IllegalArgumentException("Usage: list-services <group>");
			String[] services = listServices(args[1]);
			System.out.println(BOLD + "Services in group " + CYAN + args[1] + RESET + ":");
			for(String service: services) System.out.println("  " + BLUE + "* " + service + RESET);
			break;
		case "create-service":
		case "cs":
			if(args.length < 3) throw new IllegalArgumentException("Usage: create-service <group> <service>");
			createService(args[1], args[2]);
			System.out.println(GREEN + "Created service '" + args[2] + "' in group '" + args[1] + "'" + RESET);
			break;
		case "delete-service":
		case "ds":
			if(args.length < 3) throw new IllegalArgumentException("Usage: delete-service <group> <service>");
			deleteService(args[1], args[2]);
			System.out.println(GREEN + "Deleted service '" + args[2] + "' from group '" + args[1] + "'" + RESET);
			break;
		case "list-keys":
		case "l":
			if(args.length < 3) throw new IllegalArgumentException("Usage: list-keys <group> <service>");
			String[] keys = listKeys(args[1], args[2]);
			System.out.println(BOLD + "Keys in service " + CYAN + args[2] + RESET + " (group " + CYAN + args[1] + RESET + "):");
			for(String key: keys) System.out.println("  " + BLUE + "- " + key + RESET);
			break;
		case "get-value":
		case "g":
			if(args.length < 4) throw new IllegalArgumentException("Usage: get-value <group> <service> <key>");
			String value = getValue(args[1], args[2], args[3]);
			System.out.println(BOLD + args[3] + RESET + " = " + CYAN + value + RESET);
			break;
		case "put-value":
		case "p":
			if(args.length < 5) throw new IllegalArgumentException("Usage: put-value <group> <service> <key> <value>");
			putValue(args[1], args[2], args[3], args[4]);
			System.out.println(GREEN + "Set '" + args[3] + "' = '" + args[4] + "' in service '" + args[2] + "' (group '" + args[1] + "')" + RESET);
			break;
		case "delete-value":
		case "d":
			if(args.length < 4) throw new IllegalArgumentException("Usage: delete-value <group> <service> <key>");
			deleteValue(args[1], args[2], args[3]);
			System.out.println(GREEN + "Deleted key '" + args[3] + "' from service '" + args[2] + "' (group '" + args[1] + "')" + RESET);
			break;
		case "path-statistics":
		case "ps":
			printPathStatistics();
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
		MWRegistryClient registry = new MWRegistryClient();
		registry.shell();
	}

}
