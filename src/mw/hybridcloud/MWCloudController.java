package mw.hybridcloud;


import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class MWCloudController {

    private MWCloudPlatform platform = null;
    
    
    private MWCloudPlatform aws = null;                
    private MWCloudPlatform osc = null;               

    // AWS
    private static final String DEF_AWS_IMAGE_ID = "ami-0b44ee2dcf07ee291"; 
    private static final String DEF_AWS_FLAVOR    = "t2.nano";


    // OpenStack
    private static final String DEF_OSC_IMAGE_NAME = "debian-example";
    private static final String DEF_OSC_FLAVOR     = "i4.tiny";
    private static final String DEF_OSC_NET_NAME   = "internal";

    //private final mw.client.MWRegistryClient registryClient;

    //private final String regGroup;
    //private final String regService;

    //private static final String DEF_REG_GROUP = "gruppe8";
    //private static final String DEF_REG_SERVICE = "tweetservice";

    public MWCloudController() {
        try {
            this.aws = new MWCloudPlatformAWS();
        } catch (Throwable t) {
            System.err.println("[WARN] AWS-Provider konnte nicht initialisiert werden: " + t.getMessage());
        }
        try {
            this.osc = new MWCloudPlatformOpenStack();
        } catch (Throwable t) {
            System.err.println("[WARN] OpenStack-Provider konnte nicht initialisiert werden: " + t.getMessage());
        }

        /*this.registryClient = new mw.client.MWRegistryClient();
        this.regGroup = System.getenv().getOrDefault("MW_TWEET_GROUP", DEF_REG_GROUP);
        this.regService = System.getenv().getOrDefault("MW_TWEET_SERVICE", DEF_REG_SERVICE);*/

        this.platform = null;
    }


    private void startVM(String[] args) throws MWCloudException {
        ensurePlatformSelected();

        Map<String, String> kv = parseKeyValueArgs(args, 1);

        MWVirtualMachineConfig conf = new MWVirtualMachineConfig();
        conf.vmName       = kv.getOrDefault("vmname", kv.get("name"));

        // Image
        conf.imageId      = kv.get("imageid");
        conf.imageName    = kv.get("imagename");

        // Flavor
        conf.flavorName   = kv.get("flavorname");
        conf.flavorId     = kv.get("flavorid");

        // Netzwerk
        conf.networkId    = kv.get("networkid");    
        conf.networkName  = kv.get("networkname");  

        // Security / Keys / UserData
        conf.securityGroup= kv.get("securitygroup");
        conf.keyName      = kv.get("keyname");
        conf.userData     = kv.get("userdata");


        if (platform instanceof MWCloudPlatformAWS) {
            if (isBlank(conf.imageId)) {
                conf.imageId = DEF_AWS_IMAGE_ID; 
            }
            if (isBlank(conf.flavorName)) {
                conf.flavorName = DEF_AWS_FLAVOR;
            }
        } else if (platform instanceof MWCloudPlatformOpenStack) {
            if (isBlank(conf.imageName) && isBlank(conf.imageId)) {
                conf.imageName = DEF_OSC_IMAGE_NAME;
            }
            if (isBlank(conf.flavorName) && isBlank(conf.flavorId)) {
                conf.flavorName = DEF_OSC_FLAVOR;
            }
            if (isBlank(conf.networkName) && isBlank(conf.networkId)) {
                conf.networkName = DEF_OSC_NET_NAME;
            }
        }

        if (isBlank(conf.vmName)) {
            throw new MWCloudException("vmName fehlt (vmName=<name>).");
        }

        MWVirtualMachine vm = platform.startVM(conf);
        System.out.println("VM gestartet:");
        printVMLine(vm);

        //registerTweetVM(vm, conf);
    }

    private void deleteVM(String[] args) throws MWCloudException {
        ensurePlatformSelected();
        if (args.length < 2) {
            throw new IllegalArgumentException("Usage: delete-vm <vmId|vmName>");
        }
        String ref = args[1];

        MWVirtualMachine target = resolveVmByIdOrName(ref);
        if (target == null) {
            throw new MWCloudException("Keine passende VM gefunden für: " + ref);
        }

        //unregisterTweetVM(target);

        platform.deleteVM(target);
        System.out.println("VM terminiert: " + target.vmId + " (" + target.vmName + ")");
    }

    private void listVMs(String[] args) throws MWCloudException {
        ensurePlatformSelected();
        List<MWVirtualMachine> vms = platform.listVMs();

        System.out.printf("%-20s %-20s %-16s %-12s%n", "ID", "NAME", "PUBLIC_IP", "STATE");
        System.out.println("--------------------------------------------------------------------------------");
        for (MWVirtualMachine vm : vms) {
            System.out.printf("%-20s %-20s %-16s %-12s%n",
                    nonNull(vm.vmId),
                    nonNull(vm.vmName),
                    nonNull(vm.address),
                    nonNull(vm.lastState));
        }
        System.out.println( (vms == null ? 0 : vms.size()) + " VM(s).");
    }


    private void getCPUUsage(String[] args) throws MWCloudException {
        ensurePlatformSelected();
        if (args.length < 3) {
            throw new IllegalArgumentException("Usage: get-cpu <vmId|vmName> <seconds>");
        }
        String ref = args[1];
        int seconds;
        try {
            seconds = Integer.parseInt(args[2]);
        } catch (NumberFormatException nfe) {
            throw new IllegalArgumentException("seconds muss eine ganze Zahl sein.");
        }

        MWVirtualMachine target = resolveVmByIdOrName(ref);
        if (target == null) {
            throw new MWCloudException("Keine passende VM gefunden für: " + ref);
        }

        Double avg = platform.getCPUUsage(target, seconds);
        if (avg == null) {
            System.out.println("Keine CPU-Daten verfügbar (VM zu frisch oder Metriken nicht vorhanden).");
        } else {
            System.out.printf(Locale.ROOT, "CPU-Auslastung ∅ der letzten %d s: %.2f%%%n", seconds, avg);
        }
    }

    private void listTweetTargets() {
        MWTweetTargetSource source = new MWTweetTargetSource();
        List<String> targets = source.queryTweetTargets();
        if (targets == null) {
            System.out.println("Fehler beim Abfragen der Tweet-Targets (Registry).");
            return;
        }
        if (targets.isEmpty()) {
            System.out.println("Keine Tweet-Targets in der Registry vorhanden.");
            return;
        }
        System.out.println("Registrierte Tweet-Targets:");
        for (String t : targets) {
            System.out.println("  " + t);
        }
    }

    private void setPlatform(String[] args) {
        if(args.length < 2) throw new IllegalArgumentException("Usage: set-platform <platform (i.e. AWS|(OPENSTACK|OSC)>");

        String reqPlatform = args[1].toLowerCase();

        switch (reqPlatform) {
            case "osc":
            case "openstack":
                platform = osc;
                break;
            case "aws":
                platform = aws;
                break;
            default:
                throw new IllegalArgumentException("Invalid cloud platform (must be AWS or OSC)");
        }

        if (platform != null)
            System.out.println("Cloud platform \"" + reqPlatform  + "\" erfolgreich gesetzt.");
    }

    public void shell() {
        // Create input reader and process commands
        BufferedReader commandLine = new BufferedReader(new InputStreamReader(System.in));
        while(true) {
            // print prompt
            if (platform instanceof MWCloudPlatformOpenStack)
                System.out.print("[OSC]> ");
            else if (platform instanceof MWCloudPlatformAWS)
                System.out.print("[AWS]> ");
            else
                System.out.print("[?]> ");

            System.out.flush();

            // Read next line
            String command;
            try {
                command = commandLine.readLine();
            } catch(IOException ioe) {
                break;
            }
            if(command == null) break;
            if(command.isEmpty()) continue;

            // Prepare command
            String[] args = command.split(" ");
            if(args.length == 0) continue;
            args[0] = args[0].toLowerCase();

            //  Process command
            try {
                boolean loop = processCommand(args);
                if(!loop) break;
            } catch(IllegalArgumentException iae) {
                System.err.println(iae.getMessage());
            } catch(MWCloudException ce) {
                System.err.println("Cloud-platform error: " + ce.getMessage());
                ce.printStackTrace();
            }
        }

        // Close input reader
        try {
            commandLine.close();
        } catch(IOException ioe) {
            // Ignore
        }
    }

    private boolean processCommand(String[] args) throws MWCloudException {
        switch(args[0]) {
            case "help":
            case "h":
                System.out.println("Verfügbare Befehle:\n"
                        + "  help                       Diese Hilfe\n"
                        + "  set-platform <aws|osc>     Aktive Cloud-Plattform setzen (aws oder osc)\n"
                        + "  start-vm key=value ...     VM auf aktiver Plattform starten (siehe 'help start')\n"
                        + "  delete-vm <vmId|vmName>    VM terminieren\n"
                        + "  list-vms                   VMs auflisten\n"
                        + "  get-cpu <vm> <seconds>     CPU-Ø im Zeitfenster abfragen\n"
                        + "  quit                       Programm beenden\n"
                        + "\nKurzinfo zu start-vm Parametern:\n"
                        + "  vmName=<name> imageId=<id>|imageName=<name> flavorName=<fn>\n"
                        + "  networkId=<id>|networkName=<name> securityGroup=<sg> keyName=<key>\n"
                        + "  userData=<kvp;kvp;...>\n");
                break;
            case "set-platform":
            case "sp":
                setPlatform(args);
                break;
            case "start-vm":
            case "start":
                startVM(args);
                break;
            case "delete-vm":
            case "delete-vms":
            case "delete":
            case "del":
                deleteVM(args);
                break;
            case "list-vms":
            case "list":
            case "lv":
            case "ls":
                listVMs(args);
                break;
            case "list-targets":
            case "lt":
                listTweetTargets();
            case "get-cpu":
            case "get-cpuu":
            case "get-cpuusage":
            case "gc":
                getCPUUsage(args);
                break;
            case "exit":
            case "quit":
            case "x":
            case "q":
                return false;
            default:
                throw new IllegalArgumentException("Unbekanntes Kommando: " + args[0] + "\nNutze \"help\" für Hilfe.");
        }
        return true;
    }

    public static void main(String[] args) {
        MWCloudController cloudController = new MWCloudController();
        cloudController.shell();
    }

    // Hilfsfunktionen 

    private void ensurePlatformSelected() {
        if (platform == null) {
            throw new IllegalArgumentException("Keine Plattform gewählt. Bitte zuerst 'set-platform <aws|osc>' ausführen.");
        }
    }


    private MWVirtualMachine resolveVmByIdOrName(String ref) throws MWCloudException {
        List<MWVirtualMachine> vms = platform.listVMs();


        for (MWVirtualMachine vm : vms) {
            if (ref.equals(vm.vmId)) return vm;
        }

        MWVirtualMachine byName = null;
        for (MWVirtualMachine vm : vms) {
            if (ref.equals(vm.vmName)) {
                if (byName == null) byName = vm;
                else {
                    throw new MWCloudException("Mehrere VMs mit gleichem Namen gefunden. Bitte VM-ID verwenden.");
                }
            }
        }
        return byName;
    }

    private Map<String, String> parseKeyValueArgs(String[] args, int startIdx) {
        Map<String, String> map = new HashMap<>();
        for (int i = startIdx; i < args.length; i++) {
            String token = args[i].trim();
            if (token.isEmpty()) continue;
            int eq = token.indexOf('=');
            if (eq <= 0 || eq == token.length()-1) {
                continue;
            }
            String k = token.substring(0, eq).trim().toLowerCase(Locale.ROOT);
            String v = token.substring(eq+1).trim();
            map.put(k, v);
        }
        return map;
    }

    private void printVMLine(MWVirtualMachine vm) {
        System.out.printf("  id=%s name=%s ip=%s state=%s%n",
                nonNull(vm.vmId), nonNull(vm.vmName), nonNull(vm.address), nonNull(vm.lastState));
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private static String nonNull(String s) {
        return s == null ? "" : s;
    }

    /*private void registerTweetVM(MWVirtualMachine vm, MWVirtualMachineConfig conf) {
        if (vm == null || isBlank(vm.vmId) || isBlank(vm.address)) {
            return;
        }

        if (conf != null && conf.userData != null) {
            String ud = conf.userData.toLowerCase(Locale.ROOT);
            if (!ud.contains("tweetservice") && !ud.contains("mwtweetservice")) {
                return;
            }
        }

        String key = vm.vmId;
        String url = "http://" + vm.address + ":80/tweetservice";

        try {
            registryClient.putValue(regGroup, regService, key, url);
            System.out.println("In Registry eingetragen: [" + key + "] -> " + url);
        } catch (MWWebServiceException e) {
            System.err.println("Fehler beim Registry-Register für VM " + vm.vmId + ": " + e.getMessage());
        }
    }

    private void unregisterTweetVM(MWVirtualMachine vm) {
        if (vm == null || isBlank(vm.vmId)) {
            return;
        }
        String key = vm.vmId;
        try {
            registryClient.deleteValue(regGroup, regService, key);
            System.out.println("Aus Registry entfernt: [" + key + "]");
        } catch (MWWebServiceException e) {
            System.err.println("Fehler beim Registry-Unregister für VM " + vm.vmId + ": " + e.getMessage());
        }
    }*/

}
