package mw.hybridcloud;

import mw.client.MWRegistryClient;
import mw.client.MWWebServiceException;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.exception.SdkException;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.cloudwatch.CloudWatchClient;
import software.amazon.awssdk.services.cloudwatch.model.*;
import software.amazon.awssdk.services.ec2.Ec2Client;
import software.amazon.awssdk.services.ec2.model.*;
import software.amazon.awssdk.services.ec2.model.Tag;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;


public class MWCloudPlatformAWS implements MWCloudPlatform {

	private final Ec2Client ec2Client;
	private final CloudWatchClient cloudWatchClient;
	private final MWRegistryClient registryClient;
	private final String REGION = "eu-west-1";
	private static final String REGISTRY_GROUP = "gruppe8";
	private static final String REGISTRY_SERVICE = "tweetservice";
    private static final String USER_DATA = "group=gruppe8-bucket;jar=MWTweetService.jar;class=mw.hybridcloud.MWTweetService;parameters=http://[::]";

	public MWCloudPlatformAWS(String accessKeyId, String secretAccessKey) throws MWCloudException {
		try {

			Region awsRegion = Region.of(this.REGION);
			if (accessKeyId != null && secretAccessKey != null) {
				AwsBasicCredentials awsCreds = AwsBasicCredentials.create(accessKeyId, secretAccessKey);
				this.ec2Client = Ec2Client.builder()
						.region(awsRegion)
						.credentialsProvider(StaticCredentialsProvider.create(awsCreds))
						.build();
				this.cloudWatchClient = CloudWatchClient.builder()
						.region(awsRegion)
						.credentialsProvider(StaticCredentialsProvider.create(awsCreds))
						.build();
			} else {
				this.ec2Client = Ec2Client.builder()
						.region(awsRegion)
						.build();
			this.cloudWatchClient = CloudWatchClient.builder()
					.region(awsRegion)
					.build();
		}
		this.registryClient = new MWRegistryClient();
	} catch (SdkException e) {
		throw new MWCloudException("Failed to authenticate with AWS: " + e.getMessage(), e);
	}
}

	@Override
	public MWVirtualMachine startVM(MWVirtualMachineConfig conf) throws MWCloudException {
		if (conf == null) {
			throw new MWCloudException("Configuration cannot be null");
		}

		try {
			String imageId = conf.imageId;
			if (imageId == null) {
				imageId = "ami-0b44ee2dcf07ee291";
			}

			RunInstancesRequest.Builder runRequestBuilder = RunInstancesRequest.builder()
					.imageId(imageId)
					.minCount(1)
					.maxCount(1);

            runRequestBuilder.instanceType(InstanceType.T2_NANO);

            if(conf.keyName == null || conf.keyName.isEmpty()) {
                conf.keyName = "cip-ec2-key";
            }
            runRequestBuilder.keyName(conf.keyName);

			if (conf.securityGroup == null) {
                conf.securityGroup = "sg-b300dbc8";
			}
            runRequestBuilder.securityGroupIds(conf.securityGroup);

			if (conf.networkId == null) {
                conf.networkId = "subnet-bbf5d4f2";
			}
            runRequestBuilder.subnetId(conf.networkId);

			if (conf.userData == null) {
                conf.userData = USER_DATA;
			}
            String encodedUserData = Base64.getEncoder().encodeToString(conf.userData.getBytes());
            runRequestBuilder.userData(encodedUserData);

			if (conf.vmName != null) {
				TagSpecification tagSpec = TagSpecification.builder()
						.resourceType(ResourceType.INSTANCE)
						.tags(Tag.builder().key("Name").value(conf.vmName).build())
						.build();
				runRequestBuilder.tagSpecifications(tagSpec);
			}

			RunInstancesResponse runResponse = ec2Client.runInstances(runRequestBuilder.build());
			Instance instance = runResponse.instances().get(0);
			String instanceId = instance.instanceId();

		instance = waitForInstanceRunning(instanceId);

		String vmName = conf.vmName != null ? conf.vmName : "";
		MWVirtualMachine vm = new MWVirtualMachine(instanceId, vmName, instance.publicIpAddress());
		vm.lastState = instance.state().name().toString();

		registerVMInRegistry(vm);
		return vm;

		} catch (SdkException e) {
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
		try { //TODO: Check instance Id for valide instances ??
			TerminateInstancesRequest terminateRequest = TerminateInstancesRequest.builder()
					.instanceIds(vm_ref.vmId)
					.build();
			ec2Client.terminateInstances(terminateRequest);

			unregisterVMFromRegistry(vm_ref);

		} catch (SdkException e) {
			throw new MWCloudException("Failed to delete VM: " + e.getMessage(), e);
		}
	}

	@Override
	public List<MWVirtualMachine> listVMs() throws MWCloudException {
		List<MWVirtualMachine> vmList = new ArrayList<>();

		try {
			DescribeInstancesRequest request = DescribeInstancesRequest.builder().build();
			DescribeInstancesResponse response = ec2Client.describeInstances(request);

			for (Reservation reservation : response.reservations()) {
				for (Instance instance : reservation.instances()) {
					if (instance.state().name() == InstanceStateName.TERMINATED) {
						continue;
					}

					String vmName = "";
					if (instance.tags() != null) {
						for (Tag tag : instance.tags()) {
							if (tag.key().equals("Name")) {
								vmName = tag.value();
								break;
							}
						}
					}

					MWVirtualMachine vm = new MWVirtualMachine(
							instance.instanceId(),
							vmName,
                            instance.publicIpAddress()
					);
					vm.lastState = instance.state().name().toString();
					vmList.add(vm);
				}
			}

		} catch (SdkException e) {
			throw new MWCloudException("Failed to list VMs: " + e.getMessage(), e);
		}
		return vmList;
	}

	@Override
	public Double getCPUUsage(MWVirtualMachine vm, int seconds) throws MWCloudException {
		if (vm == null) {
			throw new MWCloudException("VM reference cannot be null");
		}

		if (vm.vmId == null) {
			throw new MWCloudException("VM ID cannot be null");
		}

		if (seconds <= 0) {
			throw new MWCloudException("Seconds must be positive");
		}

		try {
			Instant endTime = Instant.now();
			Instant startTime = endTime.minusSeconds(Math.max(300, seconds));

			GetMetricStatisticsRequest request = GetMetricStatisticsRequest.builder()
					.namespace("AWS/EC2")
					.metricName("CPUUtilization")
					.dimensions(Dimension.builder()
							.name("InstanceId")
							.value(vm.vmId)
							.build())
					.startTime(startTime)
					.endTime(endTime)
					.period(Math.max(60, seconds))
					.statistics(Statistic.AVERAGE)
					.build();
			GetMetricStatisticsResponse response = cloudWatchClient.getMetricStatistics(request);

			if (response.datapoints() != null && !response.datapoints().isEmpty()) {
				Datapoint mostRecent = response.datapoints().stream()
						.max(Comparator.comparing(Datapoint::timestamp)).get();
				return mostRecent.average();
			} else {
				return 0.0;
			}

		} catch (SdkException e) {
			throw new MWCloudException("Failed to get CPU usage: " + e.getMessage(), e);
		}
	}

	private Instance waitForInstanceRunning(String instanceId) throws MWCloudException {
		int maxAttempts = 50;
		int attempt = 0;
        Instance instance = describeInstance(instanceId);
		while (attempt < maxAttempts) {
            instance = describeInstance(instanceId);
			InstanceStateName state = instance.state().name();
			if (state == InstanceStateName.RUNNING) {
				return instance;
			} else if (state == InstanceStateName.TERMINATED ||
					   state == InstanceStateName.SHUTTING_DOWN ||
					   state == InstanceStateName.STOPPED) {
				throw new MWCloudException("Instance failed to start. Current state: " + state);
			}
            try{
                Thread.sleep(5000);
            }catch(InterruptedException e){
                throw new MWCloudException("Interrupted while waiting for instance: " + instanceId, e);
            }
			attempt++;
		}

        return instance;
	}

	private Instance describeInstance(String instanceId) throws MWCloudException {
		try {
			DescribeInstancesRequest request = DescribeInstancesRequest.builder()
					.instanceIds(instanceId)
					.build();

			DescribeInstancesResponse response = ec2Client.describeInstances(request);

			if (response.reservations().isEmpty() ||
				response.reservations().get(0).instances().isEmpty()) {
				throw new MWCloudException("Instance not found: " + instanceId);
			}

			return response.reservations().get(0).instances().get(0);

		} catch (SdkException e) {
			throw new MWCloudException("Failed to describe instance: " + e.getMessage(), e);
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

	public void close() {
		if (ec2Client != null) {
			ec2Client.close();
		}
		if (cloudWatchClient != null) {
			cloudWatchClient.close();
		}
	}
}
