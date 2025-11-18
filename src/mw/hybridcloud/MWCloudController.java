package mw.hybridcloud;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

public class MWCloudController {
	
	// ANSI Color codes for terminal output
	private static final String RESET = "\u001B[0m";
	private static final String BOLD = "\u001B[1m";
	private static final String DIM = "\u001B[2m";

	// Colors
	private static final String RED = "\u001B[31m";
	private static final String GREEN = "\u001B[32m";
	private static final String YELLOW = "\u001B[33m";
	private static final String BLUE = "\u001B[34m";
	private static final String MAGENTA = "\u001B[35m";
	private static final String CYAN = "\u001B[36m";
	private static final String WHITE = "\u001B[37m";


	private MWCloudPlatform platform = null;
	private MWCloudPlatform aws = null;
	private MWCloudPlatform osc = null;
	
	public MWCloudController() {
		printBanner();

		try {
			aws = new MWCloudPlatformAWS(null, null);
		} catch (MWCloudException e) {
			print(YELLOW, "⚠ Couldn't initialize AWS platform with system credentials: " + e.getMessage());
		}
		try {
			String username = System.getenv("OS_USERNAME");
			String password = System.getenv("OS_PASSWORD");
			String userDomainName = System.getenv("OS_USER_DOMAIN_NAME");
			String projectId = System.getenv("OS_PROJECT_ID");
			String authUrl = System.getenv("OS_AUTH_URL");
			osc = new MWCloudPlatformOpenStack(username, password, userDomainName, projectId, authUrl);
		} catch (Exception e) {
			print(YELLOW, "⚠ Couldn't initialize OpenStack platform with system credentials:" + e.getMessage());
		}

		if (aws != null) {
			platform = aws;
			print(BLUE, "Default platform set to: AWS\n");
		} else if (osc != null) {
			platform = osc;
			print(BLUE, "Default platform set to: OpenStack\n");
		}
	}

    private void scaleMode() {
        if (osc == null || aws == null) {
            print(RED, "✗ Both AWS and OpenStack platforms must be initialized for scale-mode");
            return;
        }

        print(GREEN, "Starting scale-mode...");
        List<VMMonitor> runningVms = new ArrayList<>();
        double alpha = 0.4;
        double ema = 0.0;
        double targetCPUUsage = 0.15;
        double lowTargetCPUUsage = 0.125;

        try {
            MWVirtualMachineConfig config = new MWVirtualMachineConfig();
            config.vmName = "scale-vm-" + System.currentTimeMillis();
            MWVirtualMachine initialVM = osc.startVM(config);
            int oscCount = 1;
            print(GREEN, "✓ Started initial instance: " + initialVM.vmId + " (OpenStack) - Total: 1");
            runningVms.add(new VMMonitor(initialVM,osc));

            synchronized (this) {
                while (true) {
                    this.wait(60000);

                    double observedCPUUsage = 0.0f;
                    for (VMMonitor monitor : runningVms) {
                        try {
                            monitor.lastCPUUsage = monitor.platform.getCPUUsage(monitor.vm, 60);
                            observedCPUUsage +=  monitor.lastCPUUsage;
                        } catch (MWCloudException e) {
                            print(YELLOW, "⚠ Failed to get CPU usage for VM " + monitor.vm.vmId + ": " + e.getMessage());
                        }
                    }

                    observedCPUUsage /= runningVms.size();
                    ema = alpha * (observedCPUUsage/100) + ((1 - alpha) * ema);

                    print(GREEN,"Overall System cpu usage " + String.format("%.2f%%", ema*100));
                    int desiredVmsCount =  (int) (Math.ceil(runningVms.size() * (ema / targetCPUUsage)));
                    print(GREEN,"running vms: " + runningVms.size() + " desired vms: " + desiredVmsCount );

                    // scale up
                    if (desiredVmsCount > runningVms.size()) {
                        for(int i = 0; i < desiredVmsCount - runningVms.size() ; i++){
                            MWCloudPlatform targetPlatform = oscCount < 2 ? osc : aws;
                            config = new MWVirtualMachineConfig();
                            config.vmName = "scale-vm-" + System.currentTimeMillis();
                            try {
                                MWVirtualMachine newVM = targetPlatform.startVM(config);
                                runningVms.add(new VMMonitor(newVM,targetPlatform));
                                if (targetPlatform == osc) oscCount++;
                                print(GREEN, "✓ Started instance: " + newVM.vmId + " (" +
                                        (targetPlatform == osc ? "OpenStack" : "AWS") + ") - Total: " +
                                        (runningVms.size()));
                            } catch (MWCloudException e) {
                                print(RED, "✗ Failed to start VM on " +
                                        (targetPlatform == osc ? "OpenStack" : "AWS") + ": " + e.getMessage());
                                break;
                            }
                        }
                    }

                    // scale down
                    else if ((desiredVmsCount < runningVms.size() || ema <= lowTargetCPUUsage)
                            && runningVms.size() > 1) {
                        int toDeleteAmount = desiredVmsCount == runningVms.size() ? 1 : runningVms.size() - desiredVmsCount;
                        List<VMMonitor> toDelete = runningVms.stream()
                                        .sorted(Comparator.comparing(VMMonitor::getLastCPUUsage))
                                .toList().subList(0, toDeleteAmount);
                        for(VMMonitor monitor : toDelete) {
                            runningVms.remove(monitor);
                            try{
                                if(monitor.platform == osc) oscCount--;
                                monitor.platform.deleteVM(monitor.vm);
                                print(GREEN, "✓ Deleted instance: " + monitor.vm.vmId + " (" +
                                        (monitor.platform == osc ? "OpenStack" : "AWS") + ") - Total: " +
                                        (runningVms.size()));
                            }catch(MWCloudException e){
                                print(RED, "✗ Failed to delete VM: " + monitor.vm.vmId + " on " +
                                        (monitor.platform == osc ? "OpenStack" : "AWS") + e.getMessage());
                                break;
                            }
                        }
                    }
                }
            }
        } catch (InterruptedException e) {
            print(YELLOW, "\nScale-mode interrupted");
        } catch (MWCloudException e) {
            print(RED, "✗ Scale-mode error: " + e.getMessage());
        }
    }

    private static class VMMonitor {
        MWVirtualMachine vm;
        MWCloudPlatform platform;
        Double lastCPUUsage;

        VMMonitor(MWVirtualMachine vm, MWCloudPlatform platform) {
            this.vm = vm;
            this.platform = platform;
        }

        Double getLastCPUUsage() {
            return lastCPUUsage;
        }

    }

	private void printBanner() {
		System.out.println(BOLD + CYAN);
		System.out.println("╔════════════════════════════════════════════════════════════╗");
		System.out.println("║       " + DIM + WHITE + "Hybrid cloud Management Platform" + RESET + CYAN + BOLD + "              ║");
		System.out.println("╚════════════════════════════════════════════════════════════╝");
		System.out.println(RESET);
	}

    private MWVirtualMachineConfig parseArgs(String[] args) throws MWCloudException {
        MWVirtualMachineConfig config = new MWVirtualMachineConfig();

        // Parse command-line arguments
        for (int i = 1; i < args.length; i++) {
            String arg = args[i];

            if (arg.startsWith("--")) {
                String[] parts = arg.substring(2).split("=", 2);
                String key = parts[0];
                String value = parts.length > 1 ? parts[1] : (i + 1 < args.length ? args[++i] : null);

                if (value == null) {
                    throw new MWCloudException("Missing value for argument: " + arg);
                }

                switch (key) {
                    case "name":
                        config.vmName = value;
                        break;
                    case "image":
                    case "image-id":
                        config.imageId = value;
                        break;
                    case "image-name":
                        config.imageName = value;
                        break;
                    case "flavor":
                    case "instance-type":
                    case "type":
                        config.flavorName = value;
                        break;
                    case "flavor-id":
                        config.flavorId = value;
                        break;
                    case "network":
                    case "network-id":
                    case "subnet":
                        config.networkId = value;
                        break;
                    case "network-name":
                        config.networkName = value;
                        break;
                    case "security-group":
                    case "sg":
                        config.securityGroup = value;
                        break;
                    case "key":
                    case "key-name":
                    case "keypair":
                        config.keyName = value;
                        break;
                    case "user-data":
                    case "userdata":
                        config.userData = value;
                        break;
                    default:
                        print(YELLOW, "⚠ Unknown argument: " + key);
                }
            }else{
                print(RED, "Invalid arguments formats");
            }
        }
        return config;
    }
	
	private void startVM(String[] args) {
		if (platform == null) {
			print(RED, "✗ No platform selected. Use 'set-platform' first.");
			return;
		}

		try {
			MWVirtualMachineConfig config = parseArgs(args);

			print(YELLOW, "\n⏳ Starting VM... (this may take a few minutes)");
			MWVirtualMachine vm = platform.startVM(config);
			if(!vm.lastState.equals("RUNNING")){
				System.out.println(BOLD + YELLOW + "Looks like your instance is taking longer than expected to boot"+ RESET);

			}else{
				System.out.println(BOLD + GREEN + "\n✓ VM started successfully " + RESET);
			}
			System.out.println(GREEN + "┌─ VM Details ───────────────────────────────────────────┐" + RESET);
			System.out.println(GREEN + "│ " + BOLD + "VM ID:         " + RESET + WHITE + vm.vmId + RESET);
			System.out.println(GREEN + "│ " + BOLD + "Name:          " + RESET + WHITE + vm.vmName + RESET);
			System.out.println(GREEN + "│ " + BOLD + "Public IP:     " + RESET + WHITE + vm.address + RESET);
			System.out.println(GREEN + "│ " + BOLD + "State:         " + RESET + WHITE + vm.lastState + RESET);
			System.out.println(GREEN + "└────────────────────────────────────────────────────────┘" + RESET + "\n");
		} catch (MWCloudException e) {
			print(RED, "✗ Failed to start VM: " + e.getMessage());
		}
	}

	private void printStartVMHelp() {
		System.out.println(CYAN + "\nUsage: " + BOLD + "start-vm [OPTIONS]" + RESET);
		System.out.println(WHITE + "\nOptional:");
        System.out.println("  --image=<id>           " + DIM + "AMI ID (e.g., ami-xxxxx)" + RESET);
        System.out.println("  --image-name=<name>    " + DIM + "Image name" + RESET);
		System.out.println("  --name=<name>          " + DIM + "VM name/tag" + RESET);
		System.out.println("  --type=<type>          " + DIM + "Instance type (default: t2.micro)" + RESET);
		System.out.println("  --key=<keypair>        " + DIM + "SSH key pair name" + RESET);
		System.out.println("  --sg=<group>           " + DIM + "Security group name" + RESET);
		System.out.println("  --subnet=<id>          " + DIM + "Subnet/network ID" + RESET);
		System.out.println("  --user-data=<data>     " + DIM + "User data script" + RESET);
	}
	
	private void deleteVM(String[] args) {
		if (platform == null) {
			print(RED, "✗ No platform selected. Use 'set-platform' first.");
			return;
		}

		if (args.length != 2) {
			print(RED, "✗ Error: VM ID is required");
			System.out.println(CYAN + "Usage: " + BOLD + "delete-vm <vm-id>" + RESET);
			return;
		}

		String vmId = args[1];

		MWVirtualMachine vmRef = new MWVirtualMachine(vmId, "", "");

		print(YELLOW, "⏳ Terminating VM: " + vmId + "...");

		try {
			platform.deleteVM(vmRef);
			print(GREEN, "✓ VM " + vmId + " has been terminated successfully\n");
		} catch (MWCloudException e) {
			print(RED, "✗ Failed to delete VM: " + e.getMessage());
		}
	}
	
	private void listVMs(String[] args) {
		if (platform == null) {
			print(RED, "✗ No platform selected. Use 'set-platform' first.");
			return;
		}

		print(CYAN, "Fetching VM list...");

		try {
			List<MWVirtualMachine> vms = platform.listVMs();

			if (vms.isEmpty()) {
				print(YELLOW, "No VMs found\n");
				return;
			}

			System.out.println(BOLD + BLUE + "\n┌─ Virtual Machines (" + vms.size() + ") ────────────────────────────────────────────────────────────┐" + RESET);
			System.out.println(BOLD + WHITE + "│ " +
				String.format("%-20s %-25s %-18s %-12s", "VM ID", "NAME", "PUBLIC IP", "STATE")
				 + RESET);
			System.out.println(BLUE + "├───────────────────────────────────────────────────────────────────────────────┤" + RESET);

			for (MWVirtualMachine vm : vms) {
				String stateColor = getStateColor(vm.lastState);
				String vmIdShort = vm.vmId.length() > 20 ? vm.vmId.substring(0, 17) + "..." : vm.vmId;
				String vmName = vm.vmName.length() > 25 ? vm.vmName.substring(0, 22) + "..." : vm.vmName;
				String vmIp = vm.address == null ? "N/A" : vm.address.length() > 18 ? vm.address.substring(0, 15) + "..." : vm.address;

				System.out.println(WHITE  +
					String.format("%-20s %-25s %-18s ", vmIdShort, vmName, vmIp) +
					stateColor + String.format("%-12s", vm.lastState) + WHITE + " │" + RESET);
			}

			System.out.println(BLUE + "└───────────────────────────────────────────────────────────────────────────────┘" + RESET);
		} catch (MWCloudException e) {
			print(RED, "✗ Failed to list VMs: " + e.getMessage());
		}
	}

	private String getStateColor(String state) {
		if (state == null) return WHITE;

		String stateLower = state.toLowerCase();
		if (stateLower.contains("running")) {
			return GREEN;
		} else if (stateLower.contains("stopped") || stateLower.contains("terminated")) {
			return RED;
		} else if (stateLower.contains("pending") || stateLower.contains("stopping")) {
			return YELLOW;
		} else {
			return WHITE;
		}
	}



	private void getCPUUsage(String[] args) {
		if (platform == null) {
			print(RED, "✗ No platform selected. Use 'set-platform' first.");
			return;
		}

		if (args.length < 3) {
			print(RED, "✗ Error: VM ID and timespan are required");
			System.out.println(CYAN + "Usage: " + BOLD + "get-cpu <vm-id> <seconds>" + RESET);
			return;
		}

		String vmId = args[1];
		int seconds;

		try {
			seconds = Integer.parseInt(args[2]);
		} catch (NumberFormatException e) {
			print(RED, "✗ Error: Invalid timespan. Must be a number in seconds");
			return;
		}

		if (seconds <= 0) {
			print(RED, "✗ Error: Timespan must be positive");
			return;
		}

		MWVirtualMachine vmRef = new MWVirtualMachine(vmId,"", "");

		print(CYAN, "Fetching CPU metrics for VM " + vmId + " (last " + seconds + " seconds)...");

		try {
			Double cpuUsage = platform.getCPUUsage(vmRef, seconds);
			System.out.println(cpuUsage);
			// Display CPU usage with visual bar
			System.out.println(BOLD + CYAN + "\n┌─ CPU Usage ────────────────────────────────────────────┐" + RESET);
			System.out.println(CYAN + "│ " + BOLD + "VM ID:         " + RESET + WHITE + vmId + RESET);
			System.out.println(CYAN + "│ " + BOLD + "Timespan:      " + RESET + WHITE + seconds + " seconds" + RESET);
			System.out.println(CYAN + "│ " + BOLD + "CPU Usage:     " + RESET + getCPUColor(cpuUsage) + String.format("%.2f%%", cpuUsage) + RESET);

			// Visual bar
			int barLength = 40;
			int filled = (int) Math.round((cpuUsage / 100.0) * barLength);
			StringBuilder bar = new StringBuilder();
			bar.append(CYAN + "│ " + RESET);
			bar.append(getCPUColor(cpuUsage));
			for (int i = 0; i < barLength; i++) {
				if (i < filled) {
					bar.append("█").append(getCPUColor(cpuUsage));
				} else {
					bar.append(DIM + "░" + RESET);
					break;
				}
			}
			bar.append(RESET);
			System.out.println(bar);

			System.out.println(CYAN + "└────────────────────────────────────────────────────────┘" + RESET + "\n");
		} catch (MWCloudException e) {
			print(RED, "✗ Failed to get CPU usage: " + e.getMessage());
		}
	}

	private String getCPUColor(double usage) {
		if (usage < 30) {
			return GREEN;
		} else if (usage < 70) {
			return YELLOW;
		} else {
			return RED;
		}
	}


	private void setPlatform(String[] args) throws MWCloudException {
		if(args.length < 2) {
			print(RED, "✗ Usage: set-platform <platform> [OPTIONS]");
			System.out.println(WHITE + "\nPlatforms: aws, openstack");
			System.out.println(WHITE + "\nAWS Options:");
			System.out.println("  --access-key-id=<id>        AWS access key ID");
			System.out.println("  --secret-access-key=<key>   AWS secret access key");
			System.out.println(WHITE + "\nOpenStack Options:");
			System.out.println("  --username=<username>           OpenStack username");
			System.out.println("  --password=<password>           OpenStack password");
			System.out.println("  --user-domain-name=<domain>     OpenStack user domain name");
			System.out.println("  --project-id=<id>               OpenStack project ID");
			System.out.println("  --auth-url=<url>                OpenStack auth URL");
			return;
		}

		String reqPlatform = args[1].toLowerCase();

		switch (reqPlatform) {
		case "osc":
		case "openstack":
			String username = null;
			String password = null;
			String userDomainName = null;
			String projectId = null;
			String authUrl = null;

			for (int i = 2; i < args.length; i++) {
				String arg = args[i];
				if (arg.startsWith("--")) {
					String[] parts = arg.substring(2).split("=", 2);
					String key = parts[0];
					String value = parts.length > 1 ? parts[1] : (i + 1 < args.length ? args[++i] : null);

					if (value == null) {
						throw new MWCloudException("Missing value for argument: " + arg);
					}
					switch (key) {
						case "username":
							username = value;
							break;
						case "password":
							password = value;
							break;
						case "user-domain-name":
							userDomainName = value;
							break;
						case "project-id":
							projectId = value;
							break;
						case "auth-url":
							authUrl = value;
							break;
						default:
							print(YELLOW, "⚠ Unknown OpenStack argument: " + key);
					}
				}
			}

			if (username != null || password != null || userDomainName != null ||
				projectId != null || authUrl != null) {
				// If any credential is provided, all must be provided
				if (username == null || password == null || userDomainName == null ||
					projectId == null || authUrl == null) {
					throw new MWCloudException("All OpenStack credentials must be provided: " +
						"--username, --password, --user-domain-name, --project-id, --auth-url");
				}
				try {
					osc = new MWCloudPlatformOpenStack(username, password, userDomainName, projectId, authUrl);
					platform = osc;
					print(GREEN, "✓ OpenStack platform initialized with custom credentials");
				} catch (MWCloudException e) {
					print(RED, "✗ Failed to initialize OpenStack platform: " + e.getMessage());
					throw e;
				}
			} else {
				if (osc == null) {
					print(RED, "✗ OpenStack platform is not available");
					print(YELLOW, "  Try providing credentials or set environment variables:");
					print(YELLOW, "  OS_USERNAME, OS_PASSWORD, OS_USER_DOMAIN_NAME, OS_PROJECT_ID, OS_AUTH_URL");
					return;
				}
				platform = osc;
				print(GREEN, "✓ Cloud platform \"OpenStack\" successfully set");
			}
			break;
		case "aws":
			String accessKeyId = null;
			String secretAccessKey = null;

			for (int i = 2; i < args.length; i++) {
				String arg = args[i];
				if (arg.startsWith("--")) {
					String[] parts = arg.substring(2).split("=", 2);
					String key = parts[0];
					String value = parts.length > 1 ? parts[1] : (i + 1 < args.length ? args[++i] : null);

					if (value == null) {
						throw new MWCloudException("Missing value for argument: " + arg);
					}
					switch (key) {
						case "access-key-id":
							accessKeyId = value;
							break;
						case "secret-access-key":
							secretAccessKey = value;
							break;
						default:
							print(YELLOW, "⚠ Unknown AWS argument: " + key);
					}
				}
			}

			if (accessKeyId != null || secretAccessKey != null) {
				if (accessKeyId == null || secretAccessKey == null) {
					throw new MWCloudException("Both access-key-id and secret-access-key must be provided together");
				}
				try {
					aws = new MWCloudPlatformAWS(accessKeyId, secretAccessKey);
					platform = aws;
					print(GREEN, "✓ AWS platform initialized with custom credentials");
				} catch (MWCloudException e) {
					print(RED, "✗ Failed to initialize AWS platform: " + e.getMessage());
					throw e;
				}
			} else {
				if (aws == null) {
					print(RED, "✗ AWS platform is not available");
					print(YELLOW, "  Try providing credentials: set-platform aws --access-key-id=... --secret-access-key=...");
					return;
				}
				platform = aws;
				print(GREEN, "✓ Cloud platform \"AWS\" successfully set");
			}
			break;
		default:
			throw new IllegalArgumentException("Invalid cloud platform (must be AWS or OSC)");
		}
	}

	private void print(String color, String message) {
		System.out.println(color + message + RESET);
	}
	
	public void shell() {
		// Create input reader and process commands
		BufferedReader commandLine = new BufferedReader(new InputStreamReader(System.in));
		while(true) {
			// Print prompt with color
			if (platform instanceof MWCloudPlatformOpenStack)
				System.out.print(MAGENTA + "[OSC]> " + RESET);
			else if (platform instanceof MWCloudPlatformAWS)
				System.out.print(CYAN + "[AWS]> " + RESET);
			else
				System.out.print(RED + "[?]> " + RESET);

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
			
			// Process command
			try {
				boolean loop = processCommand(args);
				if(!loop) break;
			} catch(MWCloudException ce) {
				print(RED, "✗ Error: " + ce.getMessage());
			}
		}

		try {
			commandLine.close();
		} catch(IOException ioe) {
			// Ignore
		}

		print(CYAN, "\nGoodbye!");
	}

	private boolean processCommand(String[] args) throws MWCloudException {
		switch(args[0]) {
		case "help":
		case "h":
			System.out.println(BOLD + CYAN + "\n┌─ Available Commands ───────────────────────────────────┐" + RESET);
			System.out.println(CYAN + "│ " + BOLD + WHITE + "help" + RESET + "                     " + DIM + "Print this help text" + RESET);
			System.out.println(CYAN + "│ " + BOLD + WHITE + "set-platform <platform>" + RESET + " " + DIM + "Set active cloud platform" + RESET);
			System.out.println(CYAN + "│                          " + DIM + "(use --help for options)" + RESET);
			System.out.println(CYAN + "│ " + BOLD + WHITE + "start-vm [OPTIONS]" + RESET + "       " + DIM + "Start a new VM" + RESET);
			System.out.println(CYAN + "│ " + BOLD + WHITE + "delete-vm <id>" + RESET + "          " + DIM + "Delete/terminate VM" + RESET);
			System.out.println(CYAN + "│ " + BOLD + WHITE + "list-vms" + RESET + "                 " + DIM + "List all VMs" + RESET);
			System.out.println(CYAN + "│ " + BOLD + WHITE + "get-cpu <id> <seconds>" + RESET + "  " + DIM + "Query CPU usage" + RESET);
			System.out.println(CYAN + "│ " + BOLD + WHITE + "scale-mode" + RESET + "     " + DIM + "Auto-scale VMs based on CPU" + RESET);
			System.out.println(CYAN + "│ " + BOLD + WHITE + "quit" + RESET + "                     " + DIM + "Exit this program" + RESET);
			System.out.println(CYAN + "└────────────────────────────────────────────────────────┘" + RESET);
			System.out.println(DIM + "\nTip: Type 'set-platform' or 'start-vm --help' for detailed usage" + RESET + "\n");
			break;
		case "set-platform":
		case "sp":
			setPlatform(args);
			break;
		case "start-vm":
		case "start":
			if (args.length > 1 && (args[1].equals("--help") || args[1].equals("-h"))) {
				printStartVMHelp();
			} else {
				startVM(args);
			}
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
		case "scale-mode":
		case "scale":
		case "auto-scale":
            scaleMode();
			break;
		case "exit":
		case "quit":
		case "x":
		case "q":
            if(platform instanceof MWCloudPlatformAWS){
                ((MWCloudPlatformAWS) aws).close();
            }
			return false;
		default:
			print(RED, "✗ Unknown command: " + args[0]);
			System.out.println(DIM + "Use \"help\" to list available commands" + RESET + "\n");
		}
		return true;
	}

	public static void main(String[] args) {
		MWCloudController cloudController = new MWCloudController();
		cloudController.shell();
	}

}
