package mw.hybridcloud;

import java.util.ArrayList;
import java.util.List;

import mw.client.MWRegistryClient;
import mw.client.MWWebServiceException;

public class MWTweetTargetSource {

	private static final String GROUP = "gruppe8";
	private static final String SERVICE = "tweetservice";

	private final MWRegistryClient registryClient;

	public MWTweetTargetSource() {
		this.registryClient = new MWRegistryClient();
	}

	public List<String> queryTweetTargets() {
		try {
			String[] vmIds = registryClient.listKeys(GROUP, SERVICE);

			List<String> vmAddresses = new ArrayList<>();
			for (String id : vmIds) {
				String address = registryClient.getValue(GROUP, SERVICE, id);
				if (address != null && !address.isBlank()) {
					vmAddresses.add(address);
				}
			}

			return vmAddresses;
		} catch (MWWebServiceException e) {
			return null;
		}
	}
}
