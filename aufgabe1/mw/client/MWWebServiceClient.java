package mw.client;

import mw.path.MWPath;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.GenericType;
import javax.ws.rs.core.Response;
import java.util.HashSet;
import java.util.Map;
import java.util.concurrent.Future;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

public class MWWebServiceClient extends MWShell {

    private static final String RESET = "\u001B[0m";
    private static final String BOLD = "\u001B[1m";
    private static final String GREEN = "\u001B[32m";
    private static final String BLUE = "\u001B[34m";
    private static final String CYAN = "\u001B[36m";
    private static final String YELLOW = "\u001B[33m";
    private static final String RED = "\u001B[31m";
    private static final String MAGENTA = "\u001B[35m";
    private static final String GRAY = "\u001B[90m";
    private final int TIME_OUT = 120;

    private final WebTarget facebookTarget;
    private final WebTarget pathTarget;

    public MWWebServiceClient() throws MWWebServiceException {
        Client client = ClientBuilder.newClient();
        MWRegistryClient registryClient = new MWRegistryClient();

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
        try {
            Future<Response> futureResponse = facebookTarget.path("search")
                    .queryParam("string", string)
                    .request()
                    .async()
                    .get();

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
            throw new MWWebServiceException("Failed to search", cause != null ? cause : e);
        } catch (TimeoutException e) {
            throw new MWWebServiceException("Search request timed out", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MWWebServiceException("Search request interrupted", e);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to search", e);
        }
    }

    public String getName(String id) throws MWWebServiceException {
        try {
            Future<Response> futureResponse = facebookTarget.path("names").path(id)
                    .request()
                    .async()
                    .get();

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
            throw new MWWebServiceException("Failed to get name", cause != null ? cause : e);
        } catch (TimeoutException e) {
            throw new MWWebServiceException("Get name request timed out", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MWWebServiceException("Get name request interrupted", e);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to get name", e);
        }
    }

    public String[] getNames(String[] ids) throws MWWebServiceException {
        try {
            Future<Response> futureResponse = facebookTarget.path("names")
                    .request()
                    .async()
                    .post(Entity.json(ids));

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
            throw new MWWebServiceException("Failed to get names", cause != null ? cause : e);
        } catch (TimeoutException e) {
            throw new MWWebServiceException("Get names request timed out", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MWWebServiceException("Get names request interrupted", e);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to get names", e);
        }
    }

    public String[] getFriends(String id) throws MWWebServiceException {
        try {
            Future<Response> futureResponse = facebookTarget.path("friends").path(id)
                    .request()
                    .async()
                    .get();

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
            throw new MWWebServiceException("Failed to get friends", cause != null ? cause : e);
        } catch (TimeoutException e) {
            throw new MWWebServiceException("Get friends request timed out", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MWWebServiceException("Get friends request interrupted", e);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to get friends", e);
        }
    }

    public Map<String, HashSet<String>> getFriendsBatch(String[] ids) throws MWWebServiceException {
        try {
            Future<Response> futureResponse = facebookTarget.path("friends")
                    .request()
                    .async()
                    .post(Entity.json(ids));

            Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
            checkResponse(response);
            Map<String, HashSet<String>> result = response.readEntity(new GenericType<>() {});
            response.close();
            return result;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof MWWebServiceException) {
                throw (MWWebServiceException) cause;
            }
            throw new MWWebServiceException("Failed to get friends batch", cause != null ? cause : e);
        } catch (TimeoutException e) {
            throw new MWWebServiceException("Get friends batch request timed out", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MWWebServiceException("Get friends batch request interrupted", e);
        } catch (MWWebServiceException e) {
            throw e;
        } catch (Exception e) {
            throw new MWWebServiceException("Failed to get friends batch", e);
        }
    }

    public MWPath getPath(String startId, String endId, Boolean batching) throws MWWebServiceException {
        try {
            WebTarget target = pathTarget.path("path").path(startId).path(endId);
            if (batching != null) {
                target = target.queryParam("batching", batching);
            }

            Future<Response> futureResponse = target.request().async().get();
            Response response = futureResponse.get(TIME_OUT, TimeUnit.SECONDS);
            checkResponse(response);
            MWPath result = response.readEntity(MWPath.class);
            response.close();
            return result;
        } catch (ExecutionException e) {
            Throwable cause = e.getCause();
            if (cause instanceof MWWebServiceException) {
                throw (MWWebServiceException) cause;
            }
            throw new MWWebServiceException("Failed to get path", cause != null ? cause : e);
        } catch (TimeoutException e) {
            throw new MWWebServiceException("Get path request timed out", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new MWWebServiceException("Get path request interrupted", e);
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
                System.out.println(YELLOW + "  path" + RESET + " <startID> <endID> [batching]" + GRAY + " - Find path between two users (batching: true/false, default: true)" + RESET);
                System.out.println(YELLOW + "  benchmark" + RESET + " [n]" + GRAY + " - Compare batching vs non-batching performance (default n=10)" + RESET);
                System.out.println(YELLOW + "  quit" + RESET + GRAY + " - Exit the shell" + RESET);
                break;
            case "search":
            case "s":
                if(args.length < 2) throw new IllegalArgumentException("Usage: search <string>");
                String[] ids = search(args[1]);
                System.out.println(BOLD + GREEN + "Found " + ids.length + " results:" + RESET);
                try {
                    String[] names = getNames(ids);
                    for(int i = 0; i < ids.length; i++) {
                        System.out.println(BLUE + ids[i] + RESET + " - " + names[i]);
                    }
                } catch(MWWebServiceException e) {
                    System.out.println(RED + "[Error fetching names: " + e.getMessage() + "]" + RESET);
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
                try {
                    String[] friendNames = getNames(friendIds);
                    for(int i = 0; i < friendIds.length; i++) {
                        System.out.println(BLUE + friendIds[i] + RESET + " - " + friendNames[i]);
                    }
                } catch(MWWebServiceException e) {
                    System.out.println(RED + "[Error fetching friend names: " + e.getMessage() + "]" + RESET);
                }
                break;
            case "path":
            case "p":
                if(args.length < 3) throw new IllegalArgumentException("Usage: path <startID> <endID> [batching]");
                String startId = args[1];
                String endId = args[2];
                boolean batching = true;
                if(args.length >= 4) {
                    batching = Boolean.parseBoolean(args[3]);
                }
                MWPath pathResult = getPath(startId, endId, batching);

                System.out.println(BOLD + MAGENTA + "Path from " + BLUE + startId + MAGENTA + " to " + BLUE + endId + ":" + RESET);
                String[] pathIds = pathResult.getPath();
                try {
                    String[] pathNames = getNames(pathIds);
                    for(int i = 0; i < pathIds.length; i++) {
                        String id = pathIds[i];
                        String personName = pathNames[i];
                        String arrow = (i < pathIds.length - 1) ? GREEN + " → " + RESET : "";
                        System.out.println(GRAY + "  " + (i + 1) + "." + RESET + " " + BLUE + id + RESET + " - " + BOLD + personName + RESET + arrow);
                    }
                } catch(MWWebServiceException e) {
                    System.out.println(RED + "[Error fetching path names: " + e.getMessage() + "]" + RESET);
                }
                System.out.println(GRAY + "  [Path length: " + CYAN + pathResult.getPath().length
                        + GRAY + " | IDs processed: " + CYAN + pathResult.getNumberOfIds()
                        + GRAY + " | API calls: " + CYAN + pathResult.getNumberOfCalls() + GRAY + "]" + RESET);
                break;
            case "benchmark":
            case "b":
                int n = 10;
                if(args.length >= 2) {
                    try {
                        n = Integer.parseInt(args[1]);
                        if(n <= 0) throw new IllegalArgumentException("n must be positive");
                    } catch(NumberFormatException e) {
                        throw new IllegalArgumentException("Invalid number: " + args[1]);
                    }
                }

                String benchStartId = "1694452301";
                String benchEndId = "100000859170147";

                System.out.println(BOLD + CYAN + "=== Benchmark: Batching vs Non-Batching ===" + RESET);
                System.out.println(GRAY + "Path: " + BLUE + benchStartId + GRAY + " → " + BLUE + benchEndId + RESET);
                System.out.println(GRAY + "Iterations: " + CYAN + n + RESET);
                System.out.println();

                // Benchmark with batching
                System.out.println(BOLD + GREEN + "Running WITH batching..." + RESET);
                long batchingTime = 0;
                int batchingCalls = 0;
                int batchingIds = 0;
                int pathLength = 0;

                for(int i = 0; i < n; i++) {
                    System.out.print(GRAY + "  Run " + (i+1) + "/" + n + "..." + RESET);
                    long startTime = System.nanoTime();
                    try {
                        MWPath result = getPath(benchStartId, benchEndId, true);
                        long endTime = System.nanoTime();
                        long currenTime = endTime - startTime;
                        batchingTime += currenTime;
                        batchingCalls = result.getNumberOfCalls();
                        batchingIds = result.getNumberOfIds();
                        pathLength = result.getPath().length;
                        System.out.println(GREEN + " ✓ " + GRAY + String.format("%.2f ms", currenTime / 1_000_000.0) + RESET);
                    } catch(MWWebServiceException e) {
                        System.out.println(RED + " ✗ Error: " + e.getMessage() + RESET);
                        return true;
                    }
                }

                // Benchmark without batching
                System.out.println();
                System.out.println(BOLD + YELLOW + "Running WITHOUT batching..." + RESET);
                int noBatchingCalls = 0;
                long noBatchingTime = 0;

                for(int i = 0; i < n; i++) {
                    System.out.print(GRAY + "  Run " + (i+1) + "/" + n + "..." + RESET);
                    long startTime = System.nanoTime();
                    try {
                        MWPath result = getPath(benchStartId, benchEndId, false);
                        long endTime = System.nanoTime();
                        long currenTime = endTime - startTime;
                        noBatchingTime +=  currenTime;
                        noBatchingCalls = result.getNumberOfCalls();
                        System.out.println(GREEN + " ✓ " + GRAY + String.format("%.2f ms", currenTime / 1_000_000.0) + RESET);
                    } catch(MWWebServiceException e) {
                        System.out.println(RED + " ✗ Error: " + e.getMessage() + RESET);
                        return true;
                    }
                }

                double batchingMean = batchingTime / (double)n / 1_000_000.0;
                double noBatchingMean = noBatchingTime / (double)n / 1_000_000.0;
                double speedup = noBatchingMean / batchingMean;
                double improvement = ((noBatchingMean - batchingMean) / noBatchingMean) * 100;

                // Display results
                System.out.println();
                System.out.println(BOLD + CYAN + "=== Results ===" + RESET);
                System.out.println(BOLD + GREEN + "WITH Batching:" + RESET);
                System.out.println("  Mean time:  " + CYAN + String.format("%.2f ms", batchingMean) + RESET);
                System.out.println("  API calls:  " + CYAN + batchingCalls + RESET);
                System.out.println("  IDs found:  " + CYAN + batchingIds + RESET);
                System.out.println("  Path length:" + CYAN + pathLength + RESET);

                System.out.println();
                System.out.println(BOLD + YELLOW + "WITHOUT Batching:" + RESET);
                System.out.println("  Mean time:  " + CYAN + String.format("%.2f ms", noBatchingMean) + RESET);
                System.out.println("  API calls:  " + CYAN + noBatchingCalls + RESET);

                System.out.println();
                System.out.println(BOLD + MAGENTA + "Performance Comparison:" + RESET);
                System.out.println("  Speedup:       " + GREEN + String.format("%.2fx", speedup) + RESET);
                System.out.println("  Improvement:   " + GREEN + String.format("%.1f%%", improvement) + RESET);
                System.out.println("  API reduction: " + GREEN + (noBatchingCalls - batchingCalls) + " calls" + RESET +
                                   GRAY + " (" + String.format("%.1f%%", ((noBatchingCalls - batchingCalls) / (double)noBatchingCalls) * 100) + " fewer)" + RESET);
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

