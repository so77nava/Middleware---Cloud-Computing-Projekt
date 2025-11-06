package mw.hybridcloud;

import org.openstack4j.api.Builders;
import org.openstack4j.api.OSClient.OSClientV3;
import org.openstack4j.model.common.Identifier;
import org.openstack4j.model.compute.Server;
import org.openstack4j.model.compute.ServerCreate;
import org.openstack4j.model.compute.Server.Status;
import org.openstack4j.model.network.NetFloatingIP;
import org.openstack4j.model.network.Network;
import org.openstack4j.model.network.Port;
import org.openstack4j.openstack.OSFactory;
import javax.ws.rs.client.Client;
import javax.ws.rs.client.ClientBuilder;
import javax.ws.rs.client.WebTarget;
import javax.ws.rs.core.GenericType;
import javax.ws.rs.core.MediaType;
import javax.ws.rs.core.Response;


import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.ArrayList;
import java.util.List;

public class MWCloudPlatformOpenStack implements MWCloudPlatform {

	private final OSClientV3 osClient;

	public MWCloudPlatformOpenStack(String username, String password, String userDomainName,
									String projectId, String authUrl) throws MWCloudException {
		try {

			this.osClient = OSFactory.builderV3()
					.endpoint(authUrl)
					.credentials(username, password, Identifier.byName(userDomainName))
					.scopeToProject(Identifier.byId(projectId))
					.authenticate();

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
                imageId = "45d75974-9323-460f-8c84-6a83e0971f5f";
			}

			String flavourId = conf.flavorName;
			if (flavourId == null) {
                flavourId = "6920733b-7246-4cb0-bc76-75369006aba7";
			}

			ServerCreate sc = Builders.server()
					.name(conf.vmName != null ? conf.vmName : "openstack-vm")
					.flavor(flavourId)
					.image(imageId)
					.build();

			Server server = osClient.compute().servers().bootAndWaitActive(sc,10*5000);
            String serverId = server.getId();

			String floatingIp = allocateAndAssignFloatingIP(serverId);
            osClient.compute().servers().updateMetadata(serverId, java.util.Collections.singletonMap("publicIP", floatingIp));
			MWVirtualMachine vm = new MWVirtualMachine(serverId,
					server.getName(),
					floatingIp);
			vm.lastState = server.getStatus().toString();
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

		} catch (Exception e) {
			throw new MWCloudException("Failed to delete VM: " + e.getMessage(), e);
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
    public Double getCPUUsage(MWVirtualMachine vm, int seconds) {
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
                System.err.println("Warning: Failed to get Gnocchi metrics: " + response.getStatus());
                return null;
            }

            MWGnocchiInstanceResource resource = response.readEntity(MWGnocchiInstanceResource.class);

            String cpuMetricId = resource.getMetrics().get("cpu");
            if (cpuMetricId == null) {
                System.err.println("Warning: No CPU metric found for instance");
                return null;
            }
            System.out.println(cpuMetricId);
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
                System.err.println("Warning: Failed to get CPU measurements: " + metricsResponse.getStatus());
                return null;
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
            System.err.println("Warning: Error getting CPU usage: " + e.getMessage());
            e.printStackTrace();
            return null;
        }
    }


	private String allocateAndAssignFloatingIP(String serverId) {
		try {

			Server server = osClient.compute().servers().get(serverId);
			String portId = getServerPortId(server);
			if (portId == null) {
				System.err.println("Warning: Could not find port for server");
				return getServerIpAddress(server);
			}

			NetFloatingIP availableIP = null;
			List<? extends NetFloatingIP> floatingIPs = osClient.networking().floatingip().list();

			for (NetFloatingIP ip : floatingIPs) {
				if (ip.getPortId() == null || ip.getPortId().isEmpty()) {
					availableIP = ip;
					break;
				}
			}

//			// If no available IP found, allocate a new one
//			if (availableIP == null) {
//				String externalNetworkId = getExternalNetworkId();
//				if (externalNetworkId == null) {
//					System.err.println("Warning: Could not find external network");
//					return getServerIpAddress(server);
//				}
//                System.out.println("here1");
//				availableIP = osClient.networking().floatingip()
//						.create(Builders.netFloatingIP()
//								.floatingNetworkId(externalNetworkId)
//								.build());
//			}

            if(availableIP == null) {
                System.err.println("Warning: Could not allocate/assign floating IP");
                return getServerIpAddress(server);
            }
			osClient.networking().floatingip()
					.associateToPort(availableIP.getId(), portId);

			return availableIP.getFloatingIpAddress();

		} catch (Exception e) {
			System.err.println("Warning: Could not allocate/assign floating IP: " + e.getMessage());
			e.printStackTrace();
			try {
				Server server = osClient.compute().servers().get(serverId);
				return getServerIpAddress(server);
			} catch (Exception ex) {
				return "N/A";
			}
		}
	}

	private String getServerPortId(Server server) {
		try {
			List<? extends Port> ports = osClient.networking().port().list();
			for (Port port : ports) {
				if (port.getDeviceId() != null && port.getDeviceId().equals(server.getId())) {
					return port.getId();
				}
			}
		} catch (Exception e) {
			System.err.println("Warning: Could not get port for server: " + e.getMessage());
		}
		return null;
	}

	/**
	 * Gets the external network ID (floating IP pool)
	 * @return The external network ID or null if not found
	 */
	private String getExternalNetworkId() {
		try {
			List<? extends Network> networks = osClient.networking().network().list();
			for (Network network : networks) {
				if (network.isRouterExternal()) {
					return network.getId();
				}
			}
		} catch (Exception e) {
			System.err.println("Warning: Could not get external network: " + e.getMessage());
		}
		return null;
	}

	private String getServerIpAddress(Server server) {
		// Try to get the first available IP address from any network
		if (server.getAddresses() != null && !server.getAddresses().getAddresses().isEmpty()) {
			for (List<? extends org.openstack4j.model.compute.Address> addresses :
					server.getAddresses().getAddresses().values()) {
				if (!addresses.isEmpty()) {
					return addresses.get(0).getAddr();
				}
			}
		}
		return null;
	}

}
