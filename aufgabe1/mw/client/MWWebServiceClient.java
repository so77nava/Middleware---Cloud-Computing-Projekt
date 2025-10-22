package mw.client;

import mw.path.MWPath;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

public class MWWebServiceClient extends MWShell {

    // ANSI Color codes
    private static final String RESET = "\u001B[0m";
    private static final String BOLD = "\u001B[1m";
    private static final String GREEN = "\u001B[32m";
    private static final String BLUE = "\u001B[34m";
    private static final String CYAN = "\u001B[36m";
    private static final String YELLOW = "\u001B[33m";
    private static final String RED = "\u001B[31m";
    private static final String MAGENTA = "\u001B[35m";
    private static final String GRAY = "\u001B[90m";

    private final Client client;
    private final WebTarget facebookTarget;
    private final WebTarget pathTarget;
    private final MWRegistryClient registryClient;

    public MWWebServiceClient() throws MWWebServiceException {
        this.client = ClientBuilder.newClient();
        this.registryClient = new MWRegistryClient();

        // Get Facebook service address from registry
        String facebookAddress = registryClient.getValue("i4", "facebook", "address");
        this.facebookTarget = client.target(facebookAddress);

        // Get Path service address from registry
        String pathAddress = registryClient.getValue("gruppe8", "localhostJay", "path");
        this.pathTarget = client.target(pathAddress);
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

    public String[] search(String string) throws MWWebServiceException {
        try (Response response = facebookTarget.path("search")
                .queryParam("string", string)
                .request(MediaType.APPLICATION_JSON)
                .get()) {
            checkResponse(response);
            return response.readEntity(String[].class);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to search", e);
        }
    }

    public String getName(String id) throws MWWebServiceException {
        try (Response response = facebookTarget.path("names").path(id)
                .request(MediaType.TEXT_PLAIN)
                .get()) {
            checkResponse(response);
            return response.readEntity(String.class);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to get name", e);
        }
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

    public MWPath getPath(String startId, String endId) throws MWWebServiceException {
        try (Response response = pathTarget.path("path").path(startId).path(endId)
                .request(MediaType.APPLICATION_JSON)
                .get()) {
            checkResponse(response);
            return response.readEntity(MWPath.class);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to get path", e);
        }
    }

    @Override
    protected boolean processCommand(String[] args) throws MWWebServiceException {
        switch(args[0]) {
            case "help":
            case "h":
                System.out.println(BOLD + CYAN + "Available Commands:" + RESET);
                System.out.println(YELLOW + "  help" + RESET + GRAY + " - Show this help message" + RESET);
                System.out.println(YELLOW + "  search" + RESET + " <string>" + GRAY + " - Search for users by name" + RESET);
                System.out.println(YELLOW + "  get-name" + RESET + " <id>" + GRAY + " - Get name for a user ID" + RESET);
                System.out.println(YELLOW + "  get-friends" + RESET + " <id>" + GRAY + " - Get friends list for a user" + RESET);
                System.out.println(YELLOW + "  path" + RESET + " <startID> <endID>" + GRAY + " - Find path between two users" + RESET);
                System.out.println(YELLOW + "  quit" + RESET + GRAY + " - Exit the shell" + RESET);
                break;
            case "search":
            case "s":
                if(args.length < 2) throw new IllegalArgumentException("Usage: search <string>");
                String[] ids = search(args[1]);
                System.out.println(BOLD + GREEN + "Found " + ids.length + " results:" + RESET);
                for(String id : ids) {
                    try {
                        String name = getName(id);
                        System.out.println(BLUE + id + RESET + " - " + name);
                    } catch(MWWebServiceException e) {
                        System.out.println(BLUE + id + RESET + " - " + RED + "[Error: " + e.getMessage() + "]" + RESET);
                    }
                }
                break;
            case "get-name":
            case "gn":
                if(args.length < 2) throw new IllegalArgumentException("Usage: get-name <id>");
                String name = getName(args[1]);
                System.out.println(BLUE + args[1] + RESET + " - " + BOLD + name + RESET);
                break;
            case "get-friends":
            case "gf":
                if(args.length < 2) throw new IllegalArgumentException("Usage: get-friends <id>");
                String[] friendIds = getFriends(args[1]);
                System.out.println(BOLD + GREEN + "Found " + friendIds.length + " friends:" + RESET);
                for(String friendId : friendIds) {
                    try {
                        String friendName = getName(friendId);
                        System.out.println(BLUE + friendId + RESET + " - " + friendName);
                    } catch(MWWebServiceException e) {
                        System.out.println(BLUE + friendId + RESET + " - " + RED + "[Error: " + e.getMessage() + "]" + RESET);
                    }
                }
                break;
            case "path":
            case "p":
                if(args.length < 3) throw new IllegalArgumentException("Usage: path <startID> <endID>");
                String startId = args[1];
                String endId = args[2];
                MWPath pathResult = getPath(startId, endId);

                // Format output
                System.out.println(BOLD + MAGENTA + "Path from " + BLUE + startId + MAGENTA + " to " + BLUE + endId + ":" + RESET);
                String[] pathIds = pathResult.getPath();
                for(int i = 0; i < pathIds.length; i++) {
                    String id = pathIds[i];
                    try {
                        String personName = getName(id);
                        String arrow = (i < pathIds.length - 1) ? GREEN + " → " + RESET : "";
                        System.out.println(GRAY + "  " + (i + 1) + "." + RESET + " " + BLUE + id + RESET + " - " + BOLD + personName + RESET + arrow);
                    } catch(MWWebServiceException e) {
                        String arrow = (i < pathIds.length - 1) ? GREEN + " → " + RESET : "";
                        System.out.println(GRAY + "  " + (i + 1) + "." + RESET + " " + BLUE + id + RESET + " - " + RED + "[Error: " + e.getMessage() + "]" + RESET + arrow);
                    }
                }
                System.out.println(GRAY + "  [Path length: " + CYAN + pathResult.getPath().length
                        + GRAY + " | IDs processed: " + CYAN + pathResult.getNumberOfIds()
                        + GRAY + " | API calls: " + CYAN + pathResult.getNumberOfCalls() + GRAY + "]" + RESET);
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

    public static void main(String[] args) {
        try {
            MWWebServiceClient client = new MWWebServiceClient();
            client.shell();
        } catch (MWWebServiceException e) {
            System.err.println("Failed to initialize client: " + e.getMessage());
        }
    }
}

