package mw.hybridcloud;

import java.util.ArrayList;
import java.util.List;

import mw.client.MWRegistryClient;
import mw.client.MWWebServiceException;

public class MWTweetTargetSource {

	private static final String DEFAULT_GROUP = "gruppe8";
	private static final String DEFAULT_SERVICE = "tweetservice";

	private final MWRegistryClient registryClient;
	private final String group;
	private final String service;

	public MWTweetTargetSource() {
		registryClient = new MWRegistryClient();
		group = System.getenv().getOrDefault("MW_TWEET_GROUP", DEFAULT_GROUP);
		service = System.getenv().getOrDefault("MW_TWEET_SERVICE", DEFAULT_SERVICE);
	}

	public List<String> queryTweetTargets() {
		try {
			String[] keys = registryClient.listKeys(group, service);
			List<String> targets = new ArrayList<>(keys.length);
			for (String key : keys) {
				String address = registryClient.getValue(group, service, key);
				if (address != null && !address.isBlank()) {
					targets.add(address);
				}
			}
			return targets;
		} catch (MWWebServiceException e) {
			System.err.println("Failed to query tweet targets: " + e.getMessage());
			return null;
		}
	}
}
