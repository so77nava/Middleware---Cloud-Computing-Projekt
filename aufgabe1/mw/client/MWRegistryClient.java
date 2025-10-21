package mw.client;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.WebTarget;


import javax.ws.rs.core.HttpHeaders;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Base64;
import java.util.List;

public class MWRegistryClient extends MWShell {

	private final Client client;
	private final WebTarget registryTarget;
	private final String authHeader;

	public MWRegistryClient() {
		// Initialize Jersey client
		this.client = ClientBuilder.newClient();

		// Read registry address
		String registryAddress = readRegistryAddress();
		this.registryTarget = client.target(registryAddress);

		// Read credentials and prepare Basic Auth header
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
		try (Response response = registryTarget.request(MediaType.APPLICATION_JSON).get()) {
			checkResponse(response);
			return response.readEntity(String[].class);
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
		try (Response response = registryTarget.path(group).request(MediaType.APPLICATION_JSON).get()) {
			checkResponse(response);
			return response.readEntity(String[].class);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to list services", e);
		}
	}

	public void createService(String group, String service) throws MWWebServiceException {
		try (Response response = registryTarget.path(group).path(service)
				.request()
				.header(HttpHeaders.AUTHORIZATION, authHeader)
				.put(Entity.text(""))) {
			checkResponse(response);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to create service", e);
		}
	}

	public void deleteService(String group, String service) throws MWWebServiceException {
		try (Response response = registryTarget.path(group).path(service)
				.request()
				.header(HttpHeaders.AUTHORIZATION, authHeader)
				.delete()) {
			checkResponse(response);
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
		try (Response response = registryTarget.path(group).path(service)
				.request(MediaType.APPLICATION_JSON).get()) {
			checkResponse(response);
			return response.readEntity(String[].class);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to list keys", e);
		}
	}

	public String getValue(String group, String service, String key) throws MWWebServiceException {
		try (Response response = registryTarget.path(group).path(service).path(key)
				.request(MediaType.TEXT_PLAIN).get()) {
			checkResponse(response);
			return response.readEntity(String.class);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to get value", e);
		}
	}

	public void putValue(String group, String service, String key, String value) throws MWWebServiceException {
		try (Response response = registryTarget.path(group).path(service).path(key)
				.request()
				.header(HttpHeaders.AUTHORIZATION, authHeader)
				.put(Entity.text(value))) {
			checkResponse(response);
		} catch (MWWebServiceException e) {
			throw e;
		} catch (Exception e) {
			throw new MWWebServiceException("Failed to put value", e);
		}
	}

	public void deleteValue(String group, String service, String key) throws MWWebServiceException {
		try (Response response = registryTarget.path(group).path(service).path(key)
				.request()
				.header(HttpHeaders.AUTHORIZATION, authHeader)
				.delete()) {
			checkResponse(response);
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
		System.out.println("  Group  |  #IDs  | #Calls");
		System.out.println("---------+--------+--------");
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
			System.out.println(String.format("%-8s | %6s | %6s", group, numberOfIDs, numberOfCalls));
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
			System.out.println("The following commands are available:\n"
					+ "  help\n"
					+ "  list-groups\n"
					+ "  list-services <group>\n"
					+ "  create-service <group> <service>\n"
					+ "  delete-service <group> <service>\n"
					+ "  list-keys <group> <service>\n"
					+ "  get-value <group> <service> <key>\n"
					+ "  put-value <group> <service> <key> <value>\n"
					+ "  delete-value <group> <service> <key>\n"
					+ "  path-statistics\n"
					+ "  quit"
			);
			break;
		case "list-groups":
		case "lg":
			String[] groups = listGroups();
			for(String group: groups) System.out.println(group);
			break;
		case "list-services":
		case "ls":
			if(args.length < 2) throw new IllegalArgumentException("Usage: list-services <group>");
			String[] services = listServices(args[1]);
			for(String service: services) System.out.println(service);
			break;
		case "create-service":
		case "cs":
			if(args.length < 3) throw new IllegalArgumentException("Usage: create-service <group> <service>");
			createService(args[1], args[2]);
			break;
		case "delete-service":
		case "ds":
			if(args.length < 3) throw new IllegalArgumentException("Usage: delete-service <group> <service>");
			deleteService(args[1], args[2]);
			break;
		case "list-keys":
		case "l":
			if(args.length < 3) throw new IllegalArgumentException("Usage: list-keys <group> <service>");
			String[] keys = listKeys(args[1], args[2]);
			for(String key: keys) System.out.println(key);
			break;
		case "get-value":
		case "g":
			if(args.length < 4) throw new IllegalArgumentException("Usage: get-value <group> <service> <key>");
			String value = getValue(args[1], args[2], args[3]);
			System.out.println(value);
			break;
		case "put-value":
		case "p":
			if(args.length < 5) throw new IllegalArgumentException("Usage: put-value <group> <service> <key> <value>");
			putValue(args[1], args[2], args[3], args[4]);
			break;
		case "delete-value":
		case "d":
			if(args.length < 4) throw new IllegalArgumentException("Usage: delete-value <group> <service> <key>");
			deleteValue(args[1], args[2], args[3]);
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
