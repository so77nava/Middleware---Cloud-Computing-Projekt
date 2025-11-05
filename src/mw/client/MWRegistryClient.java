package mw.client;

import java.util.Objects;

import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.Entity;
import javax.ws.rs.client.Invocation;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;




public class MWRegistryClient extends MWShell {

    // #############
    // # INTERNALS #
    // #############


    private final Client http;
    private final String baseUrl;


    private enum AuthMode { NONE, BASIC, TOKEN }
    private final AuthMode authMode;
    private final String authTokenOrBasic;

    public MWRegistryClient() {
        this.http = ClientBuilder.newClient();
        this.baseUrl = "http://i4mw.informatik.uni-erlangen.de:18080";
        String user = System.getenv("MW_REG_USER");
        String pass = System.getenv("MW_REG_PASS");
        String token = System.getenv("MW_REG_TOKEN");
        if (token != null && !token.isBlank()) {
            this.authMode = AuthMode.TOKEN;
            this.authTokenOrBasic = token;
        } else if (user != null && !user.isBlank() && pass != null) {
            this.authMode = AuthMode.BASIC;
            this.authTokenOrBasic = user + ":" + pass;
        } else {
            this.authMode = AuthMode.NONE;
            this.authTokenOrBasic = null;
        }
    }




    private Invocation.Builder prepareWriteRequest(WebTarget t) {
        Invocation.Builder b = t.request(MediaType.TEXT_PLAIN_TYPE);
        if (authMode == AuthMode.BASIC) {
            String basic = java.util.Base64.getEncoder().encodeToString(authTokenOrBasic.getBytes());
            b = b.header("Authorization", "Basic " + basic);
        } else if (authMode == AuthMode.TOKEN) {
            b = b.header("X-Auth-Token", authTokenOrBasic);
        }
        return b;
    }

    private String[] getAsStringArray(String path) throws MWWebServiceException {
        Response r = null;
        try {
            WebTarget t = http.target(baseUrl).path(path);
            r = t.request(MediaType.APPLICATION_JSON_TYPE).get();
            ensureOk(r, "GET " + path);
            String[] arr = r.readEntity(String[].class);
            return arr != null ? arr : new String[0];
        } catch (Exception e) {
            throw new MWWebServiceException("GET fehlgeschlagen: " + path, e);
        } finally {
            if (r != null) r.close();
        }
    }


    private String getAsPlain(String path) throws MWWebServiceException {
        Response r = null;
        try {
            WebTarget t = http.target(baseUrl).path(path);
            r = t.request(MediaType.TEXT_PLAIN_TYPE).get();
            ensureOk(r, "GET " + path);
            return r.readEntity(String.class);
        } catch (Exception e) {
            throw new MWWebServiceException("GET fehlgeschlagen: " + path, e);
        } finally {
            if (r != null) r.close();
        }
    }



    private void ensureOk(Response r, String context) throws MWWebServiceException {
        int status = r.getStatus();
        if (status < 200 || status >= 300) {
            String msg = r.hasEntity() ? safeReadBody(r) : ""; //("HTTP " + status);
            throw new MWWebServiceException(context + " fehlgeschlagen: HTTP " + status + " /response: " + msg);
        }
    }

    private String safeReadBody(Response r) {
        try { return r.readEntity(String.class); }
        catch (Exception ignore) { return ""; }
    }


    private String encode(String s) {
        return java.net.URLEncoder.encode(s, java.nio.charset.StandardCharsets.UTF_8);
    }

    // ##########
    // # GROUPS #
    // ##########

    public String[] listGroups() throws MWWebServiceException {
        return getAsStringArray("/registry");
    }


    // ############
    // # SERVICES #
    // ############

    public String[] listServices(String group) throws MWWebServiceException {
        Objects.requireNonNull(group, "group");
        String path = "/registry/" + encode(group);
        return getAsStringArray(path);
    }


    public void createService(String group, String service) throws MWWebServiceException {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(service, "service");

        Response r = null;
        try {

            WebTarget t = http.target(baseUrl).path(
                    "/registry/" + encode(group) + "/" + encode(service)
            );

            Invocation.Builder b = prepareWriteRequest(t);

            r = b.put(Entity.entity("", MediaType.TEXT_PLAIN_TYPE));

            ensureOk(r, "createService");

        } catch (MWWebServiceException wse) {
            throw wse;
        } catch (Exception e) {
            throw new MWWebServiceException(
                    "Fehler bei createService (Client-Fehler): " + e.getMessage(), e
            );
        } finally {
            if (r != null) r.close();
        }
    }

    public void deleteService(String group, String service) throws MWWebServiceException {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(service, "service");

        Response r = null;
        try {

            WebTarget t = http.target(baseUrl).path(
                    "/registry/" + encode(group) + "/" + encode(service)
            );

            Invocation.Builder b = prepareWriteRequest(t);

            r = b.delete();

            ensureOk(r, "deleteService");

        } catch (MWWebServiceException wse) {
            throw wse;
        } catch (Exception e) {
            throw new MWWebServiceException(
                    "Fehler bei deleteService (Client-Fehler): " + e.getMessage(), e
            );
        } finally {
            if (r != null) r.close();
        }
    }


    // ###########
    // # ENTRIES #
    // ###########

    public String[] listKeys(String group, String service) throws MWWebServiceException {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(service, "service");

        String path = "/registry/" + encode(group) + "/" + encode(service);
        return getAsStringArray(path);
    }

    public String getValue(String group, String service, String key) throws MWWebServiceException {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(key, "key");

        String path = "/registry/" + encode(group) + "/" + encode(service) + "/" + encode(key);
        return getAsPlain(path);
    }

    public void putValue(String group, String service, String key, String value) throws MWWebServiceException {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");

        Response r = null;
        try {
            WebTarget t = http.target(baseUrl).path(
                    "/registry/" + encode(group) + "/" + encode(service) + "/" + encode(key)
            );

            Invocation.Builder b = prepareWriteRequest(t);


            r = b.put(Entity.entity(value, MediaType.TEXT_PLAIN_TYPE));
            ensureOk(r, "putValue");
        } catch (Exception e) {
            throw new MWWebServiceException("Fehler bei putValue", e);
        } finally {
            if (r != null) r.close();
        }
    }

    public void deleteValue(String group, String service, String key) throws MWWebServiceException {
        Objects.requireNonNull(group, "group");
        Objects.requireNonNull(service, "service");
        Objects.requireNonNull(key, "key");

        Response r = null;
        try {
            WebTarget t = http.target(baseUrl).path(
                    "/registry/" + encode(group) + "/" + encode(service) + "/" + encode(key)
            );

            Invocation.Builder b = prepareWriteRequest(t);
            r = b.delete();
            ensureOk(r, "deleteValue");
        } catch (Exception e) {
            throw new MWWebServiceException("Fehler bei deleteValue", e);
        } finally {
            if (r != null) r.close();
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
