package mw.client;

import mw.path.MWPath;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

public class MWWebServiceClient extends MWShell {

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
                System.out.println("The following commands are available:\n"
                        + "  help\n"
                        + "  search <string>\n"
                        + "  get-name <id>\n"
                        + "  get-friends <id>\n"
                        + "  path <startID> <endID>\n"
                        + "  quit"
                );
                break;
            case "search":
            case "s":
                if(args.length < 2) throw new IllegalArgumentException("Usage: search <string>");
                String[] ids = search(args[1]);
                System.out.println("Found " + ids.length + " results:");
                for(String id : ids) {
                    try {
                        String name = getName(id);
                        System.out.println(id + " - " + name);
                    } catch(MWWebServiceException e) {
                        System.out.println(id + " - [Error: " + e.getMessage() + "]");
                    }
                }
                break;
            case "get-name":
            case "gn":
                if(args.length < 2) throw new IllegalArgumentException("Usage: get-name <id>");
                String name = getName(args[1]);
                System.out.println(args[1] + " - " + name);
                break;
            case "get-friends":
            case "gf":
                if(args.length < 2) throw new IllegalArgumentException("Usage: get-friends <id>");
                String[] friendIds = getFriends(args[1]);
                System.out.println("Found " + friendIds.length + " friends:");
                for(String friendId : friendIds) {
                    try {
                        String friendName = getName(friendId);
                        System.out.println(friendId + " - " + friendName);
                    } catch(MWWebServiceException e) {
                        System.out.println(friendId + " - [Error: " + e.getMessage() + "]");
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
                System.out.println("Path from " + startId + " to " + endId + ":");
                String[] pathIds = pathResult.getPath();
                for(int i = 0; i < pathIds.length; i++) {
                    String id = pathIds[i];
                    try {
                        String personName = getName(id);
                        String arrow = (i < pathIds.length - 1) ? " →" : "";
                        System.out.println("  " + (i + 1) + ". " + id + " - " + personName + arrow);
                    } catch(MWWebServiceException e) {
                        String arrow = (i < pathIds.length - 1) ? " →" : "";
                        System.out.println("  " + (i + 1) + ". " + id + " - [Error: " + e.getMessage() + "]" + arrow);
                    }
                }
                System.out.println(" [Path length: " + pathResult.getPath().length
                        + " | IDs processed: " + pathResult.getNumberOfIds()
                        + " | API calls: " + pathResult.getNumberOfCalls() + "]");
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

