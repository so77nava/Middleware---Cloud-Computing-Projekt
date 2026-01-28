package mw.zookeeper;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.ObjectInputStream;
import java.io.ObjectOutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;


/**
 * Proxy class allowing a client to access the ZooKeeper service.
 * 
 * Note: The implementation of this class is not thread-safe.
 */
public class MWZooKeeper {

	private static List<String> replicaAddresses = new ArrayList<>();
	private static Random random = new Random();
	private static boolean persistentConnection = true;

	public static void main(String[] args) {
		if (args.length > 0) {
			persistentConnection = Boolean.parseBoolean(args[0]);
		}

		loadReplicaPorts();

		MWZooKeeper zk = new MWZooKeeper();

		System.out.println("ZooKeeper Shell - Type 'help' for commands, 'exit' to quit");
		System.out.println("Persistent Connection: " + persistentConnection);

		java.util.Scanner scanner = new java.util.Scanner(System.in);

		while (true) {
			System.out.print("> ");
			String line = scanner.nextLine().trim();

			if (line.isEmpty()) {
				continue;
			}

			String[] cmdArgs = parseCommandLine(line);
			if (cmdArgs.length == 0) {
				continue;
			}

			String command = cmdArgs[0].toLowerCase();

			if (command.equals("exit") || command.equals("quit")) {
				System.out.println("Goodbye!");
				break;
			}

			if (command.equals("help")) {
				printHelp();
				continue;
			}

			if (command.equals("benchmark")) {
				try {
					if (cmdArgs.length < 2) {
						System.err.println("Error: benchmark command requires <n> argument");
						continue;
					}
					int n = Integer.parseInt(cmdArgs[1]);
					runBenchmark(zk, n);
				} catch (NumberFormatException e) {
					System.err.println("FAILED: Invalid number - " + e.getMessage());
				}
				continue;
			}

			try {
				processCommand(zk, cmdArgs);
			} catch (MWZooKeeperException e) {
				System.err.println("FAILED: " + e.getMessage());
			} catch (NumberFormatException e) {
				System.err.println("FAILED: Invalid version number - " + e.getMessage());
			} catch (ArrayIndexOutOfBoundsException e) {
				System.err.println("FAILED: Missing required argument(s)");
				printHelp();
			}
		}

		scanner.close();
	}

	private static void loadReplicaPorts() {
		try (BufferedReader br = new BufferedReader(new FileReader("mw/zookeeper/replicas_address.txt"))) {
			String line;
			while ((line = br.readLine()) != null) {
				line = line.trim();
				if (!line.isEmpty()) {
					replicaAddresses.add(line);
				}
			}
		} catch (IOException e) {
			System.err.println("Warning: Could not load replicas_address.txt, using default localhost:12345");
			replicaAddresses.add("localhost:12345");
		}
	}

	private static String getRandomAddress() {
		return replicaAddresses.get(random.nextInt(replicaAddresses.size()));
	}

	private static void runBenchmark(MWZooKeeper zk, int n) {
		String basePath = "/benchmark_" + System.currentTimeMillis();
		long totalReadTime = 0;
		long totalWriteTime = 0;
		int successfulReads = 0;
		int successfulWrites = 0;

		System.out.println("Running benchmark with " + n + " operations...");

		try {
			connectToReplica(zk);
			String createPath = zk.create(basePath, "initial".getBytes(StandardCharsets.UTF_8), false);
			System.out.println("Created benchmark path: " + createPath);
		} catch (Exception e) {
			System.err.println("Failed to create benchmark path: " + e.getMessage());
			return;
		}

		for (int i = 0; i < n; i++) {
			try {
				connectToReplica(zk);
				long start = System.nanoTime();
				String data = "data_" + i;
				zk.setData(basePath, data.getBytes(StandardCharsets.UTF_8), -1);
				long end = System.nanoTime();
				totalWriteTime += (end - start);
				successfulWrites++;
			} catch (Exception e) {
				System.err.println("Write operation " + i + " failed: " + e.getMessage());
			}

			try {
				connectToReplica(zk);
				long start = System.nanoTime();
				MWZooKeeperStat stat = new MWZooKeeperStat();
				zk.getData(basePath, stat);
				long end = System.nanoTime();
				totalReadTime += (end - start);
				successfulReads++;
			} catch (Exception e) {
				System.err.println("Read operation " + i + " failed: " + e.getMessage());
			}

			if (i % 2 == 0 && i < n / 2) {
				try {
					connectToReplica(zk);
					String subPath = basePath + "/node_" + i;
					long start = System.nanoTime();
					zk.create(subPath, ("sub_" + i).getBytes(StandardCharsets.UTF_8), false);
					long end = System.nanoTime();
					totalWriteTime += (end - start);
					successfulWrites++;
				} catch (Exception e) {
					System.err.println("Create operation " + i + " failed: " + e.getMessage());
				}
			}
		}

		double avgReadTime = successfulReads > 0 ? (totalReadTime / 1_000_000.0) / successfulReads : 0;
		double avgWriteTime = successfulWrites > 0 ? (totalWriteTime / 1_000_000.0) / successfulWrites : 0;

		System.out.println("\nBenchmark Results:");
		System.out.println("reads: " + String.format("%.2f", avgReadTime) + " ms");
		System.out.println("writes: " + String.format("%.2f", avgWriteTime) + " ms");
		System.out.println("Successful reads: " + successfulReads);
		System.out.println("Successful writes: " + successfulWrites);
	}

	private static void connectToReplica(MWZooKeeper zk) throws IOException {
		if (persistentConnection && zk.socket != null && !zk.socket.isClosed()) {
			return;
		}

		if (!persistentConnection && zk.socket != null && !zk.socket.isClosed()) {
			try {
				zk.closeConnection();
			} catch (IOException ignored) {
			}
		}

		String address = getRandomAddress();
		String[] parts = address.split(":");
		String host = parts[0];
		int port = Integer.parseInt(parts[1]);
		zk.openConnection(host, port);
	}

	private void passiveReplication() throws IOException, MWZooKeeperException {
		Socket[] sockets = new Socket[3];
		ObjectOutputStream[] oss = new ObjectOutputStream[sockets.length];
		ObjectInputStream[] iss = new ObjectInputStream[sockets.length];

		for (int i = 0; i < 3; i++) {
			String address = replicaAddresses.get(i);
			String[] parts = address.split(":");
			String host = parts[0];
			int port = Integer.parseInt(parts[1]);
			try { // open connections
				sockets[i] = new Socket(host, port);
				oss[i] = new ObjectOutputStream(sockets[i].getOutputStream());
				iss[i] = new ObjectInputStream(sockets[i].getInputStream());
			} catch (IOException e) {}
		}

		String path = "passiveReplication_"+System.currentTimeMillis();
		int randomIndex = new Random().nextInt(3);
		setSocket(sockets[randomIndex],iss[randomIndex],oss[randomIndex]);
		int version = 0;
		byte[] data = new byte[1];
		new Random().nextBytes(data);
		create(path,data,false);
		System.out.printf("Data created on replica %s for value %d\n",socket.getInetAddress().getHostName(),data[0]);
		while(true){
			new Random().nextBytes(data);
			setData(path,data,version++);
			System.out.printf("Data set on replica %s for value %d\n",socket.getInetAddress().getHostName(),data[0]);
			int secondIndex = (randomIndex + 1 )%3;
			setSocket(sockets[secondIndex],iss[secondIndex],oss[secondIndex]); // contact second replica
			byte[] received  = getData(path,new MWZooKeeperStat());
			System.out.printf("For replica %s expected data %d , received data %d\n",socket.getInetAddress().getHostName()
					,data[0],received[0]);
			if(received[0] != data[0]){
				break;
			}

			int thirdIndex = (randomIndex + 2)%3;
			setSocket(sockets[thirdIndex],iss[thirdIndex],oss[thirdIndex]); // contact third replica
			received  = getData(path,new MWZooKeeperStat());
			System.out.printf("For replica %s expected data %d , received data %d\n",socket.getInetAddress().getHostName()
					,data[0],received[0]);
			if(received[0] != data[0]){
				break;
			}

		}


	}

	private void setSocket(Socket socket,ObjectInputStream in,ObjectOutputStream out) throws IOException {
		this.socket = socket;
		this.socket.setTcpNoDelay(true);
		this.socketInput = in;
		this.socketOutput = out;
	}

	private static void printHelp() {
		System.out.println("Available commands:");
		System.out.println("  create <path> <data> [ephemeral]  - Create a node (ephemeral: true/false, default: false)");
		System.out.println("  delete <path> [version]           - Delete a node (version: default -1 for any version)");
		System.out.println("  set <path> <data> [version]       - Set data on a node (version: default -1 for any version)");
		System.out.println("  get <path>                        - Get data from a node");
		System.out.println("  benchmark <n>                     - Run benchmark with n operations");
		System.out.println("  pr                                - Test for passive replication");
		System.out.println("  help                              - Show this help message");
		System.out.println("  exit                              - Exit the shell");
		System.out.println("                                    - Exit the shell");

	}

	private static String[] parseCommandLine(String line) {
		java.util.List<String> tokens = new java.util.ArrayList<>();
		StringBuilder current = new StringBuilder();
		boolean inQuotes = false;

		for (int i = 0; i < line.length(); i++) {
			char c = line.charAt(i);
			if (c == '"') {
				inQuotes = !inQuotes;
			} else if (c == ' ' && !inQuotes) {
				if (current.length() > 0) {
					tokens.add(current.toString());
					current = new StringBuilder();
				}
			} else {
				current.append(c);
			}
		}

		if (current.length() > 0) {
			tokens.add(current.toString());
		}

		return tokens.toArray(new String[0]);
	}

	private static void processCommand(MWZooKeeper zk, String[] args) throws MWZooKeeperException {
		String command = args[0].toLowerCase();

		try {
			connectToReplica(zk);
		} catch (IOException e) {
			throw new MWZooKeeperException("Failed to connect to replica: " + e.getMessage());
		}

		switch (command) {
			case "create":
				if (args.length < 3) {
					System.err.println("Error: create command requires <path> and <data> arguments");
					return;
				}
				String path = args[1];
				String data = args[2];
				boolean ephemeral = args.length > 3 && Boolean.parseBoolean(args[3]);
				String createdPath = zk.create(path, data.getBytes(StandardCharsets.UTF_8), ephemeral);
				System.out.println("SUCCESS: Node created at path: " + createdPath);
				break;

			case "delete":
				if (args.length < 2) {
					System.err.println("Error: delete command requires <path> argument");
					return;
				}
				path = args[1];
				int deleteVersion = args.length > 2 ? Integer.parseInt(args[2]) : -1;
				zk.delete(path, deleteVersion);
				System.out.println("SUCCESS: Node deleted at path: " + path);
				break;

			case "set":
				if (args.length < 3) {
					System.err.println("Error: set command requires <path> and <data> arguments");
					return;
				}
				path = args[1];
				String setData = args[2];
				int setVersion = args.length > 3 ? Integer.parseInt(args[3]) : -1;
				MWZooKeeperStat stat = zk.setData(path, setData.getBytes(StandardCharsets.UTF_8), setVersion);
				System.out.println("SUCCESS: Data set at path: " + path + ", version: " + stat.getVersion());
				break;

			case "get":
				if (args.length < 2) {
					System.err.println("Error: get command requires <path> argument");
					return;
				}
				path = args[1];
				MWZooKeeperStat getStat = new MWZooKeeperStat();
				byte[] getData = zk.getData(path, getStat);
				String dataStr = new String(getData, StandardCharsets.UTF_8);
				System.out.println("SUCCESS: Data retrieved from path: " + path);
				System.out.println("Data: " + dataStr);
				System.out.println("Version: " + getStat.getVersion());
				break;

			case "pr":
				try{
					zk.passiveReplication();
				}catch(Exception e){
					e.printStackTrace();
				}
				break;

			default:
				System.err.println("Error: Unknown command '" + command + "'. Type 'help' for available commands.");
		}
	}

	// #####################
	// # ZOOKEEPER METHODS #
	// #####################

	public String create(String path, byte[] data, boolean ephemeral) throws MWZooKeeperException {
		MWZooKeeperRequest request = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, path);
		request.setData(data);
		request.setEphemeral(ephemeral);
		MWZooKeeperResponse response = sendReceive(request);
		return response.getPath(); // Throws an exception in case of error
	}

	public void delete(String path, int version) throws MWZooKeeperException {
		MWZooKeeperRequest request = new MWZooKeeperRequest(MWZooKeeperOperation.DELETE, path);
		request.setVersion(version);
		MWZooKeeperResponse response = sendReceive(request);
		response.getPath(); // Throws an exception in case of error
	}

	public MWZooKeeperStat setData(String path, byte[] data, int version) throws MWZooKeeperException {
		MWZooKeeperRequest request = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, path);
		request.setData(data);
		request.setVersion(version);
		MWZooKeeperResponse response = sendReceive(request);
		return response.getStat(); // Throws an exception in case of error
	}
	
	public byte[] getData(String path, MWZooKeeperStat stat) throws MWZooKeeperException {
		MWZooKeeperRequest request = new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, path);
		MWZooKeeperResponse response = sendReceive(request);
		MWZooKeeperStat responseStat = response.getStat(); // Throws an exception in case of error
		if(responseStat == null) throw new MWZooKeeperException("The response did not include a stat object");
		responseStat.copyTo(stat);
		return response.getData();
	}


	// ##########################
	// # COMMUNICATION HANDLING #
	// ##########################

	private Socket socket;
	private ObjectOutputStream socketOutput;
	private ObjectInputStream socketInput;


	public void openConnection(String host, int port) throws IOException {
		socket = new Socket(host, port);
		socket.setTcpNoDelay(true);
		socketOutput = new ObjectOutputStream(socket.getOutputStream());
		socketInput = new ObjectInputStream(socket.getInputStream());
	}
	
	public void closeConnection() throws IOException {
		socketOutput.close();
		socketInput.close();
		socket.close();
	}

	private MWZooKeeperResponse sendReceive(MWZooKeeperRequest request) throws MWZooKeeperException {
		// Check whether connection has been established
		if((socketOutput == null) || (socketInput == null)) throw new MWZooKeeperException("No connection to ZooKeeper. Please call openConnection() first.");
		
		// Exchange messages
		try {
			socketOutput.writeObject(request);
			socketOutput.flush();
			return (MWZooKeeperResponse) socketInput.readObject();
		} catch(Exception e) {
			throw new MWZooKeeperException(e.toString());
		}
	}

}
