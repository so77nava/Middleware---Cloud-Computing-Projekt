package mw.hybridcloud;

import software.amazon.awssdk.annotations.NotNull;

public class MWVirtualMachine {

	public final String vmId;
	public String vmName = "";
	public String address = "";
	public String lastState;

	public MWVirtualMachine(String vmId, @NotNull String  vmName, @NotNull String address) {
		this.vmId = vmId;
		this.vmName = vmName;
		this.address = address;
		this.lastState = "unknown";
	}

	@Override
	public String toString() {
		return String.format("%s | %s | %s | %s", vmId, vmName, address, lastState);
	}

}
