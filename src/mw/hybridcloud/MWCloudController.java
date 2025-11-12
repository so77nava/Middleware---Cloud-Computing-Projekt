package mw.hybridcloud;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Interaktive Shell zur Ansteuerung der Hybrid-Cloud.
 *
 * Unterstützte Befehle:
 *   help
 *   set-platform <aws|osc>
 *   start-vm key=value ...
 *   delete-vm <vmId|vmName>
 *   list-vms
 *   get-cpu <vmId|vmName> <seconds>
 *
 * Wichtige Defaults (aus Aufgabenstellung / Handout):
 *   - AWS:   Region eu-west-1 (über SDK-Defaults), Instanztyp t2.nano, AMI ami-0b44ee2dcf07ee291
 *   - OSC:   Netzwerk "internal", Flavor "i4.tiny", Image "debian-example"
 *
 * Hinweise:
 *   - start-vm erwartet provider-agnostische Felder in MWVirtualMachineConfig (imageId/Name, flavorName, networkId/Name, keyName, securityGroup, userData, vmName).
 *   - Für AWS sollten mind. imageId (AMI), subnetId (als networkId), keyName und (optional) securityGroup gesetzt sein.
 *   - Für OpenStack reichen Name, Image/Flavor/Netz (per Name oder ID).
 */
public class MWCloudController {

    private MWCloudPlatform platform = null;           // aktuell aktive Plattform (aws oder osc)
    private MWCloudPlatform aws = null;                // AWS-Implementierung
    private MWCloudPlatform osc = null;                // OpenStack-Implementierung

    // ---- Provider-Defaults gemäß Aufgabenblatt ----
    // AWS
    private static final String DEF_AWS_IMAGE_ID = "ami-0b44ee2dcf07ee291"; // Region eu-west-1
    private static final String DEF_AWS_FLAVOR    = "t2.nano";

    // OpenStack
    private static final String DEF_OSC_IMAGE_NAME = "debian-example";
    private static final String DEF_OSC_FLAVOR     = "i4.tiny";
    private static final String DEF_OSC_NET_NAME   = "internal";

    public MWCloudController() {
        // Provider initialisieren (Auth findet plattformspezifisch im jeweiligen Konstruktor statt)
        // → Für AWS: DefaultCredentialsProvider/Region; Für OpenStack: in deiner MWCloudPlatformOpenStack im Konstruktor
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

        // Standardmäßig keine Plattform gesetzt; der/die Nutzer:in wählt mit set-platform.
        this.platform = null;
    }

    /**
     * Startet eine VM auf der aktiven Plattform.
     * Nutzung:
     *   start-vm vmName=<name> [imageId=<id>|imageName=<name>] [flavorName=<t>]
     *            [networkId=<id>|networkName=<name>] [securityGroup=<sg>] [keyName=<key>]
     *            [userData=<semicolon-separated KVPs>]
     *
     * Beispiele:
     *   # AWS (Subnet als networkId, SG optional, Key Pflicht):
     *   start-vm vmName=aws-demo imageId=ami-0b44ee2dcf07ee291 keyName=gruppeX networkId=subnet-abc123 securityGroup=sg-ff00aa userData=group=gruppeX-bkt;jar=MWTweetService.jar;class=mw.tweet.MWTweetService;parameters=http://0.0.0.0:8080/tweetservice
     *
     *   # OpenStack (per Namen):
     *   start-vm vmName=osc-demo imageName=debian-example flavorName=i4.tiny networkName=internal
     */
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
        conf.networkId    = kv.get("networkid");    // AWS: Subnet-ID
        conf.networkName  = kv.get("networkname");  // OpenStack: Netzname

        // Security / Keys / UserData
        conf.securityGroup= kv.get("securitygroup");
        conf.keyName      = kv.get("keyname");
        conf.userData     = kv.get("userdata");

        // Providerabhängige sinnvolle Defaults setzen, wenn nicht angegeben
        if (platform instanceof MWCloudPlatformAWS) {
            if (isBlank(conf.imageId)) {
                conf.imageId = DEF_AWS_IMAGE_ID; // Default-AMI laut Aufgabenstellung
            }
            if (isBlank(conf.flavorName)) {
                conf.flavorName = DEF_AWS_FLAVOR;
            }
            // Hinweis: Für AWS muss networkId typischerweise die Subnet-ID sein (kein Default hier).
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

        // Minimale Plausibilitätschecks
        if (isBlank(conf.vmName)) {
            throw new MWCloudException("vmName fehlt (vmName=<name>).");
        }

        // VM starten (blockierend laut Aufgabenstellung) und Ergebnis ausgeben
        MWVirtualMachine vm = platform.startVM(conf);
        System.out.println("VM gestartet:");
        printVMLine(vm);
    }

    /**
     * Löscht/terminiert eine VM anhand ID oder Name.
     * Nutzung:
     *   delete-vm <vmId|vmName>
     */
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

        platform.deleteVM(target);
        System.out.println("VM terminiert: " + target.vmId + " (" + target.vmName + ")");
    }

    /**
     * Listet VMs der aktiven Plattform.
     * Nutzung:
     *   list-vms
     */
    private void listVMs(String[] args) throws MWCloudException {
        ensurePlatformSelected();
        List<MWVirtualMachine> vms = platform.listVMs();

        // Tabellarische Ausgabe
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

    /**
     * Fragt die CPU-Auslastung (Durchschnitt im Zeitfenster) ab.
     * Nutzung:
     *   get-cpu <vmId|vmName> <seconds>
     */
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
        // Eingabe lesen und Befehle ausführen
        BufferedReader commandLine = new BufferedReader(new InputStreamReader(System.in));
        while(true) {
            // Prompt abhängig von aktiver Plattform
            if (platform instanceof MWCloudPlatformOpenStack)
                System.out.print("[OSC]> ");
            else if (platform instanceof MWCloudPlatformAWS)
                System.out.print("[AWS]> ");
            else
                System.out.print("[?]> ");

            System.out.flush();

            // Nächste Zeile lesen
            String command;
            try {
                command = commandLine.readLine();
            } catch(IOException ioe) {
                break;
            }
            if(command == null) break;
            if(command.isEmpty()) continue;

            // Kommandoparse
            String[] args = command.split(" ");
            if(args.length == 0) continue;
            args[0] = args[0].toLowerCase();

            // Verarbeitung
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

        // Reader schließen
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

    // -----------------------------
    // Hilfsfunktionen (intern)
    // -----------------------------

    // Prüft, ob eine Plattform gewählt wurde
    private void ensurePlatformSelected() {
        if (platform == null) {
            throw new IllegalArgumentException("Keine Plattform gewählt. Bitte zuerst 'set-platform <aws|osc>' ausführen.");
        }
    }

    // Sucht VM per ID oder (falls eindeutig) per Name
    private MWVirtualMachine resolveVmByIdOrName(String ref) throws MWCloudException {
        List<MWVirtualMachine> vms = platform.listVMs();

        // 1) Direkter ID-Treffer
        for (MWVirtualMachine vm : vms) {
            if (ref.equals(vm.vmId)) return vm;
        }
        // 2) Eindeutiger Name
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

    // key=value-Argumente ab Offset parsen; Keys in Kleinbuchstaben
    private Map<String, String> parseKeyValueArgs(String[] args, int startIdx) {
        Map<String, String> map = new HashMap<>();
        for (int i = startIdx; i < args.length; i++) {
            String token = args[i].trim();
            if (token.isEmpty()) continue;
            int eq = token.indexOf('=');
            if (eq <= 0 || eq == token.length()-1) {
                // Ein-Wort-Argument ignorieren (könnte ein Tippfehler sein)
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
}
