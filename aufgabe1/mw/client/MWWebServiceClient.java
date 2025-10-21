package mw.client;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;

public class MWWebServiceClient extends MWShell {

    private final Client client;
    private final WebTarget facebookTarget;
    private final MWRegistryClient registryClient;

    public MWWebServiceClient() throws MWWebServiceException {
        this.client = ClientBuilder.newClient();
        this.registryClient = new MWRegistryClient();

        // Get Facebook service address from registry
        String facebookAddress = registryClient.getValue("i4", "facebook", "address");
        this.facebookTarget = client.target(facebookAddress);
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

