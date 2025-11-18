package mw.hybridcloud;

import mw.client.MWWebServiceException;
import mw.client.MWRegistryClient;
import org.openstack4j.api.Builders;
import org.openstack4j.api.OSClient.OSClientV3;
import org.openstack4j.model.common.Identifier;
import org.openstack4j.model.compute.Server;
import org.openstack4j.model.compute.ServerCreate;
import org.openstack4j.model.compute.Server.Status;
import org.openstack4j.model.network.NetFloatingIP;
import org.openstack4j.model.network.Network;
import org.openstack4j.model.network.Port;
import org.openstack4j.model.network.options.PortListOptions;
import org.openstack4j.openstack.OSFactory;
import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.GenericType;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;

public class MWCloudPlatformOpenStack implements MWCloudPlatform {

	private final OSClientV3 osClient;
    private final MWRegistryClient registryClient;
    private static final String REGISTRY_GROUP = "gruppe8";
    private static final String REGISTRY_SERVICE = "runningVms";
    private static final String USER_DATA = "group=gruppe8-bucket;jar=MWTweetService.jar;class=mw.hybridcloud.MWTweetService;parameters=http://[::]";
	public MWCloudPlatformOpenStack(String username, String password, String userDomainName,
									String projectId, String authUrl) throws MWCloudException {
		try {

			this.osClient = OSFactory.builderV3()
					.endpoint(authUrl)
					.credentials(username, password, Identifier.byName(userDomainName))
					.scopeToProject(Identifier.byId(projectId))
					.authenticate();

            this.registryClient = new MWRegistryClient();

		} catch (Exception e) {
			throw new MWCloudException("Failed to authenticate with OpenStack: " + e.getMessage(), e);
		}
	}

	@Override
	public MWVirtualMachine startVM(MWVirtualMachineConfig conf) throws MWCloudException {
		if (conf == null) {
			throw new MWCloudException("Configuration cannot be null");
		}
		try {
			String imageId = conf.imageName;
			if (imageId == null) {
                imageId = "6ee14d97-0b73-4c53-853d-e82787472761";
			}

			String flavourId = conf.flavorName;
			if (flavourId == null) {
                flavourId = "6920733b-7246-4cb0-bc76-75369006aba7";
			}
            if(conf.userData == null){
                conf.userData = USER_DATA;
            }
            if(conf.vmName == null){
                conf.vmName = "openstack-vm-" + System.currentTimeMillis();
            }
			ServerCreate sc = Builders.server()
					.name(conf.vmName)
					.flavor(flavourId)
					.image(imageId)
                    .keypairName("gruppe8")
                    .userData(Base64.getEncoder().encodeToString(conf.userData.getBytes()))
					.build();
			Server server = osClient.compute().servers().bootAndWaitActive(sc,50*5000);
            String serverId = server.getId();

			String floatingIp = allocateAndAssignFloatingIP(serverId);
            osClient.compute().servers().updateMetadata(serverId, java.util.Collections.singletonMap("publicIP", floatingIp));
			MWVirtualMachine vm = new MWVirtualMachine(serverId,
					server.getName(),
					floatingIp);
			vm.lastState = server.getStatus().toString();
            registerVMInRegistry(vm);
			return vm;

		} catch (Exception e) {
			throw new MWCloudException("Failed to start VM: " + e.getMessage(), e);
		}
	}

	@Override
	public void deleteVM(MWVirtualMachine vm_ref) throws MWCloudException {
		if (vm_ref == null) {
			throw new MWCloudException("VM reference cannot be null");
		}

		if (vm_ref.vmId == null) {
			throw new MWCloudException("VM ID cannot be null");
		}

		try {
			osClient.compute().servers().delete(vm_ref.vmId);

            unregisterVMFromRegistry(vm_ref);

		} catch (Exception e) {
			throw new MWCloudException("Failed to delete VM: " + e.getMessage(), e);
		}
	}

    private void registerVMInRegistry(MWVirtualMachine vm) throws MWCloudException {
        try {
            String key = vm.vmId;
            String value = "http://"+vm.address+":80/tweetservice/";
            registryClient.putValue(REGISTRY_GROUP, REGISTRY_SERVICE, key, value);
        } catch (MWWebServiceException e) {
            throw new MWCloudException("Failed to register VM in registry: " + e.getMessage(), e);
        }
    }

    private void unregisterVMFromRegistry(MWVirtualMachine vm) throws MWCloudException {
        try {
            String key = vm.vmId;
            registryClient.deleteValue(REGISTRY_GROUP, REGISTRY_SERVICE, key);
        } catch (MWWebServiceException e) {
            throw new MWCloudException("Failed to unregister VM from registry: " + e.getMessage(), e);
        }
    }

	@Override
	public List<MWVirtualMachine> listVMs() throws MWCloudException {
		List<MWVirtualMachine> vmList = new ArrayList<>();

		try {
			List<? extends Server> servers = osClient.compute().servers().list();

			for (Server server : servers) {
				if (server.getStatus() == Status.DELETED) {
					continue;
				}

				String ipAddress = osClient.compute().servers().getMetadata(server.getId()).get("publicIP");
				MWVirtualMachine vm = new MWVirtualMachine(
						server.getId(),
						server.getName(),
						ipAddress
				);
				vm.lastState = server.getStatus().toString();
				vmList.add(vm);
			}

		} catch (Exception e) {
			throw new MWCloudException("Failed to list VMs: " + e.getMessage(), e);
		}
		return vmList;
	}

    @Override
    public Double getCPUUsage(MWVirtualMachine vm, int seconds) throws MWCloudException {
        try {

            Client client = ClientBuilder.newClient();

            String gnocchiUrl = "https://i4cloud1.informatik.uni-erlangen.de:8041"; //TODO Over service catalogue
            WebTarget target = client.target(gnocchiUrl)
                    .path("v1/resource/instance/" + vm.vmId);


            String token = osClient.getToken().getId();
            Response response = target.request(MediaType.APPLICATION_JSON)
                    .header("X-Auth-Token", token)
                    .get();

            if (response.getStatus() != 200) {
                throw new MWCloudException("Failed to get Gnocchi metrics: HTTP " + response.getStatus());
            }

            MWGnocchiInstanceResource resource = response.readEntity(MWGnocchiInstanceResource.class);

            String cpuMetricId = resource.getMetrics().get("cpu");
            if (cpuMetricId == null) {
                throw new MWCloudException("No CPU metric found for instance");
            }
            String startTime = java.time.Instant.now()
                    .minusSeconds(seconds)
                    .toString();

            WebTarget metricsTarget = client.target(gnocchiUrl)
                    .path("v1/metric/" + cpuMetricId + "/measures")
                    .queryParam("start", startTime)
                    .queryParam("aggregation", "mean");

            Response metricsResponse = metricsTarget.request(MediaType.APPLICATION_JSON)
                    .header("X-Auth-Token", token)
                    .get();

            if (metricsResponse.getStatus() != 200) {
                throw new MWCloudException("Failed to get CPU measurements: HTTP " + metricsResponse.getStatus());
            }

            List<List<Object>> measurements = metricsResponse.readEntity(
                    new GenericType<>() {});

            if (measurements.isEmpty()) {
                return 0.0;
            }
            List<Object> lastMeasurement = measurements.get(measurements.size() - 1);
            Number cpuValue = (Number) lastMeasurement.get(2);
            return cpuValue.doubleValue() / 10E9;

        } catch (Exception e) {
            throw new MWCloudException("Failed to get CPU metrics: " + e.getMessage(), e);
        }
    }


	private String allocateAndAssignFloatingIP(String serverId) throws  MWCloudException {
		try {
			Server server = osClient.compute().servers().get(serverId);
			String portId = getServerPortId(server);
			if (portId == null) {
                throw new MWCloudException("Could not allocate/assign floating IP");
			}

			NetFloatingIP availableIP = null;
			List<? extends NetFloatingIP> floatingIPs = osClient.networking().floatingip().list();

			for (NetFloatingIP ip : floatingIPs) {
				if (ip.getPortId() == null || ip.getPortId().isEmpty()) {
					availableIP = ip;
					break;
				}
			}

			// If no available IP found, allocate a new one
			if (availableIP == null) {
				String externalNetworkId = getExternalNetworkId();
				if (externalNetworkId == null) {
                    throw new MWCloudException("Could not allocate/assign floating IP");
				}
				availableIP = osClient.networking().floatingip()
						.create(Builders.netFloatingIP()
								.floatingNetworkId(externalNetworkId)
								.build());
			}

            if(availableIP == null) {
                throw new MWCloudException("Could not allocate/assign floating IP");
            }
			osClient.networking().floatingip()
					.associateToPort(availableIP.getId(), portId);

			return availableIP.getFloatingIpAddress();

		} catch (Exception e) {
            throw new MWCloudException("Could not allocate/assign floating IP");
		}
	}

	private String getServerPortId(Server server) {
        List<? extends Port> ports = osClient.networking().port().list(PortListOptions.create().deviceId(server.getId()));
        return ports.get(0).getId();
	}

	private String getExternalNetworkId() throws MWCloudException {
		try {
			List<? extends Network> networks = osClient.networking().network().list();
			for (Network network : networks) {
				if (network.isRouterExternal()) {
					return network.getId();
				}
			}
			return null;
		} catch (Exception e) {
			throw new MWCloudException("Failed to get external network ID: " + e.getMessage(), e);
		}
	}



}
