package mw.hybridcloud;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Objects;

import org.openstack4j.api.Builders;
import org.openstack4j.api.OSClient;
import org.openstack4j.api.exceptions.ResponseException;
import org.openstack4j.model.common.ActionResponse;
import org.openstack4j.model.common.Identifier;
import org.openstack4j.model.compute.Server;
import org.openstack4j.model.compute.Server.Status;
import org.openstack4j.model.compute.ServerCreate;
import org.openstack4j.model.network.NetFloatingIP;
import org.openstack4j.model.network.Port;
import org.openstack4j.model.network.options.PortListOptions;
import org.openstack4j.model.telemetry.Sample;
import org.openstack4j.openstack.OSFactory;

import mw.client.MWWebServiceException;



public class MWCloudPlatformOpenStack implements MWCloudPlatform {

    private OSClient.OSClientV3 os;

    private final mw.client.MWRegistryClient registryClient;

    private final String regGroup;
    private final String regService;

    private static final String DEF_REG_GROUP = "gruppe8";
    private static final String DEF_REG_SERVICE = "tweetservice";

    public MWCloudPlatformOpenStack() throws MWCloudException {
        try {
            String authUrl = requireEnv("OS_AUTH_URL");
            String user = requireEnv("OS_USERNAME");
            String password = requireEnv("OS_PASSWORD");
            String domain = requireEnv("OS_USER_DOMAIN_NAME");
            String project = requireEnv("OS_PROJECT_NAME");
            String projectDomain = System.getenv("OS_PROJECT_DOMAIN_NAME");

            this.os = OSFactory.builderV3()
                    .endpoint(authUrl)
                    .credentials(user, password, Identifier.byName(domain))
                    .scopeToProject(Identifier.byName(project), 
                                    projectDomain == null ? Identifier.byName(domain) : Identifier.byName(projectDomain))
                    .authenticate();

                    this.registryClient = new mw.client.MWRegistryClient();
                    this.regGroup = System.getenv().getOrDefault("MW_TWEET_GROUP", DEF_REG_GROUP);
                    this.regService = System.getenv().getOrDefault("MW_TWEET_SERVICE", DEF_REG_SERVICE);
        } catch (Exception e) {
            throw new MWCloudException("Fehler bei der OpenStack-Authentifizierung: " + e.getMessage(), e);
        }
    }

    @Override
    public MWVirtualMachine startVM(MWVirtualMachineConfig conf) throws MWCloudException {
        Objects.requireNonNull(conf, "Konfiguration darf nicht null sein.");
        if (isBlank(conf.vmName)) throw new MWCloudException("vmName ist erforderlich.");

        try {
            String imageId = getImageId(conf);
            String flavorId = getFlavorId(conf);
            String networkId = getNetworkId(conf);

            conf.userData = "group=gruppe8-bucket;jar=MWTweetService.jar;class=mw.hybridcloud.MWTweetService;parameters=http://[::]";

            String userDataB64 = Base64.getEncoder()
                    .encodeToString(conf.userData.getBytes(StandardCharsets.UTF_8));

            ServerCreate sc = Builders.server()
                    .name(conf.vmName)
                    .flavor(flavorId)
                    .image(imageId)
                    .networks(List.of(networkId))
                    .keypairName(conf.keyName)
                    .userData(userDataB64)
                    .build();

            Server server = os.compute().servers().boot(sc);

            waitForServerStatus(server.getId(), Status.ACTIVE, 600);

            String ip = getPublicIp(server);

            MWVirtualMachine vm = new MWVirtualMachine(server.getId(), conf.vmName, ip);
            vm.lastState = "running";
            
            registerTweetVM(vm, conf);
            
            return vm;


        } catch (Exception e) {
            throw new MWCloudException("Fehler beim Starten einer OpenStack-VM: " + e.getMessage(), e);
        }
    }

    @Override
    public void deleteVM(MWVirtualMachine vmRef) throws MWCloudException {
        if (vmRef == null || isBlank(vmRef.vmId))
            throw new MWCloudException("Ungültige VM-Referenz.");

        try {
            ActionResponse resp = os.compute().servers().delete(vmRef.vmId);
            if (!resp.isSuccess()) {
                throw new MWCloudException("Fehler beim Löschen: " + resp.getFault());
            }
            unregisterTweetVM(vmRef);
        } catch (ResponseException e) {
            throw new MWCloudException("OpenStack-Fehler beim Löschen: " + e.getMessage(), e);
        }
    }

    @Override
    public List<MWVirtualMachine> listVMs() throws MWCloudException {
        try {
            List<? extends Server> servers = os.compute().servers().list();
            List<MWVirtualMachine> result = new ArrayList<>();

            for (Server s : servers) {
                String ip = (s.getAccessIPv4() != null && !s.getAccessIPv4().isEmpty())
                        ? s.getAccessIPv4()
                        : firstAddress(s);
                MWVirtualMachine vm = new MWVirtualMachine(s.getId(), s.getName(), ip);
                vm.lastState = s.getStatus().toString();
                result.add(vm);
            }

            return result;
        } catch (Exception e) {
            throw new MWCloudException("Fehler beim Auflisten von OpenStack-VMs: " + e.getMessage(), e);
        }
    }

    @Override
    public Double getCPUUsage(MWVirtualMachine vm, int seconds) throws MWCloudException {
        if (vm == null || isBlank(vm.vmId))
        throw new MWCloudException("Ungültige VM-Referenz.");

		try {
			Instant end = Instant.now();
			Instant start = end.minusSeconds(seconds);

			// CPU-Metriken abrufen
			List<? extends Sample> samples = (List<? extends Sample>) os.telemetry().meters()
					.samples("cpu_util"); 

			if (samples == null || samples.isEmpty()) {
				return null;
			}

			double sum = 0.0;
			int count = 0;
			for (Sample s : samples) {
				if (s.getResourceId().equals(vm.vmId)) {
					try {
						sum += Double.parseDouble(s.getVolume().toString());
						count++;
					} catch (NumberFormatException ignored) { }
				}
			}
			return count == 0 ? null : sum / count;

		} catch (Exception e) {
			throw new MWCloudException("Fehler beim Abrufen der CPU-Auslastung: " + e.getMessage(), e);
		}
    }


    private String getImageId(MWVirtualMachineConfig conf) throws MWCloudException {
        if (!isBlank(conf.imageId)) return conf.imageId;
        if (isBlank(conf.imageName))
            throw new MWCloudException("Image muss per ID oder Name angegeben werden.");
        return os.compute().images().list()
                .stream()
                .filter(i -> i.getName().equals(conf.imageName))
                .findFirst()
                .orElseThrow(() -> new MWCloudException("Kein Image mit Name " + conf.imageName + " gefunden."))
                .getId();
    }

    private String getFlavorId(MWVirtualMachineConfig conf) throws MWCloudException {
        if (!isBlank(conf.flavorId)) return conf.flavorId;
        if (isBlank(conf.flavorName))
            throw new MWCloudException("Flavor muss per ID oder Name angegeben werden.");
        return os.compute().flavors().list()
                .stream()
                .filter(f -> f.getName().equals(conf.flavorName))
                .findFirst()
                .orElseThrow(() -> new MWCloudException("Kein Flavor mit Name " + conf.flavorName + " gefunden."))
                .getId();
    }

    private String getNetworkId(MWVirtualMachineConfig conf) throws MWCloudException {
        if (!isBlank(conf.networkId)) return conf.networkId;
        if (isBlank(conf.networkName))
            throw new MWCloudException("Netzwerk muss per ID oder Name angegeben werden.");
        return os.networking().network().list()
                .stream()
                .filter(n -> n.getName().equals(conf.networkName))
                .findFirst()
                .orElseThrow(() -> new MWCloudException("Kein Netzwerk mit Name " + conf.networkName + " gefunden."))
                .getId();
    }

    private void waitForServerStatus(String serverId, Status target, int timeoutSeconds)
            throws MWCloudException, InterruptedException {
        long start = System.currentTimeMillis();
        while (true) {
            Server s = os.compute().servers().get(serverId);
            if (s.getStatus() == target)
                return;
            if (s.getStatus() == Status.ERROR)
                throw new MWCloudException("Serverstatus = ERROR beim Starten.");
            if ((System.currentTimeMillis() - start) > timeoutSeconds * 1000L)
                throw new MWCloudException("Timeout beim Warten auf Status " + target);
            Thread.sleep(3000);
        }
    }

    private String getPublicIp(Server server) {

        NetFloatingIP availableIP = null;
        List<? extends NetFloatingIP> floatingIPs = os.networking().floatingip().list();

        for (NetFloatingIP ip : floatingIPs) {
            if (ip.getPortId() == null || ip.getPortId().isEmpty()) {
                availableIP = ip;
                break;
            }
        }
        List<? extends Port> ports = os.networking().port().list(PortListOptions.create().deviceId(server.getId()));

        os.networking().floatingip().associateToPort(availableIP.getId(), ports.get(0).getId() );

        return availableIP.getFloatingIpAddress();
    }

    private String firstAddress(Server s) {
        if (s.getAddresses() == null || s.getAddresses().getAddresses().isEmpty())
            return "";
        return s.getAddresses().getAddresses().values().stream()
                .flatMap(List::stream)
                .findFirst()
                .map(addr -> addr.getAddr())
                .orElse("");
    }

    private static String requireEnv(String key) throws MWCloudException {
        String val = System.getenv(key);
        if (val == null || val.isBlank())
            throw new MWCloudException("Fehlende Umgebungsvariable: " + key);
        return val;
    }

    private static boolean isBlank(String s) {
        return s == null || s.trim().isEmpty();
    }

    private void registerTweetVM(MWVirtualMachine vm, MWVirtualMachineConfig conf) {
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
    }
}
