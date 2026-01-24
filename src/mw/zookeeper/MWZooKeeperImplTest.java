package mw.zookeeper;

import java.io.*;
import java.util.UUID;

public class MWZooKeeperImplTest {

	public static void main(String[] args) {
		MWZooKeeperImplTest test = new MWZooKeeperImplTest();
		System.out.println("Testing MWZooKeeperImpl, feel free to add own test cases");
		System.out.println("NOTE: The tests only cover a selected subset of MWZooKeeperImpl");
		System.out.println();
		System.out.println("testCreateRead: Check that a node can be read after creating it");
		test.testCreateRead();
		System.out.println("testSimpleSet: Check that setting data twice works as expected");
		test.testSimpleSet();
		System.out.println("testConditionalSet: Test node version check for the setData operation");
		test.testConditionalSet();
		System.out.println("testSetReplication: Test that transactions work after replication");
		test.testSetReplication();
		System.out.println("testPassiveReplication: Test that MWZooKeeperImpl seems to implement passive replication");
		test.testPassiveReplication();
		System.out.println("testPassiveReplicationWithPendingTransactions: Test passive replication with unapplied transactions");
		test.testPassiveReplicationWithPendingTransactions();
		System.out.println("testMultiplePendingTransactionsSameVersion: Test multiple pending transactions on same version");
		test.testMultiplePendingTransactionsSameVersion();
		System.out.println("testOutOfOrderApplyWithMultiplePending: Test out-of-order apply with multiple pending transactions");
		test.testOutOfOrderApplyWithMultiplePending();
		System.out.println("testEphemeralNodeCreationAndValidation: Test ephemeral nodes must be leaf nodes");
		test.testEphemeralNodeCreationAndValidation();
		System.out.println("testEphemeralNodeAtomicDeletion: Test atomic deletion of ephemeral nodes blocks other operations");
		test.testEphemeralNodeAtomicDeletion();
		System.out.println("SUCCESS: Tests completed successfully");
	}

	private MWZooKeeperImpl newImpl() {
		// TODO: adjust constructor invocation if necessary
		return new MWZooKeeperImpl();
	}


	// Short notation of test cases:
	// Process a write <operation> and create transaction <txn> with the given zxid: process(<operation>) = <txn>
	// The suffix '(error)' for <txn> marks an error transaction
	// Set <data> on the node with <path> if <version> matches or <version> == -1: set(<path>,<data>,version=<version>)
	// Apply transaction <txn> to the replica state: apply(<txn>) == <result>
	// Process read request for node <path> with <result>: read(<path>) -> <result>
	// <result> can either be the 'ok' if the node exists or 'err' if the node does not exist
	// The label '<leader/follower>: ' denotes that the following commands would be executed by a specific replica
	void testCreateRead() {
		// process(create(a))=1, read(a) -> err, apply(1), read(a) -> ok
		// Detailed explanation:
		// 1. process a request to create node "a" to generate a transaction and assign it zxid 1
		// 2. try to read node "a". This must fail as the transaction is not yet applied
		// 3. apply the transaction with zxid 1
		// 4. try to read node "a". Now the created node must be returned
		MWZooKeeperImpl state = newImpl();
		String nodePath = "/abcdefg";
		MWZooKeeperResponse readResult = state.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertTrue(isResultException(readResult), "Initial state is not empty");

		MWZooKeeperRequest createRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, nodePath);
		createRequest.setData(new byte[] {'4', '2'});
		MWZooKeeperTxn createTxn = state.processWriteRequest(createRequest, 1);
		readResult = state.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertTrue(isResultException(readResult), "Read before confirmed create operation must fail");

		MWZooKeeperResponse createResponse = state.applyTxn(createTxn, 1);
		assertNoException(createResponse, "Create request must succeed");

		readResult = state.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Read after create must succeed");
	}

	void testSimpleSet() {
		// process(set(a,41,version=-1))=1, process(set(a,42,version=-1))=2, apply(1) == ok, apply(2) == ok
		// Detailed explanation:
		// 1. process an unconditional set request for node "a" to "41" and generate a transaction with zxid 1
		// 2. process an unconditional set request for node "a" to "42" and generate a transaction with zxid 2
		// 3. apply the transaction with zxid 1 and check that it succeeded
		// 4. apply the transaction with zxid 2 and check that it succeeded
		String nodePath = "/abcdefg";
		MWZooKeeperImpl state = newImplWithNode(nodePath);
		MWZooKeeperRequest setRequest1 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest1.setData(new byte[] {41});
		MWZooKeeperTxn set1Txn = state.processWriteRequest(setRequest1, 2);

		// The expected node version in the request defaults to -1, which is the wildcard version.
		// That is -1 always matches, independent of the current node version.
		MWZooKeeperRequest setRequest2 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest2.setData(new byte[] {42});
		MWZooKeeperTxn set2Txn = state.processWriteRequest(setRequest2, 3);

		MWZooKeeperResponse set1Response = state.applyTxn(set1Txn, 2);
		assertNoException(set1Response, "Set request must succeed");
		checkData(nodePath, state, (byte)41);

		MWZooKeeperResponse set2Response = state.applyTxn(set2Txn, 3);
		assertNoException(set2Response, "Set request must succeed");
		checkData(nodePath, state, (byte)42);
	}

	void testConditionalSet() {
		// process(set(a,41,version=1))=1, process(set(a,42,version=1))=2, apply(1) == ok, apply(2) == err
		// Detailed explanation:
		// 1. process a conditional set request for node "a" to "41" if version==1 and generate a transaction with zxid 1
		// 2. process a conditional set request for node "a" to "42" if version==1 and generate a transaction with zxid 2
		// 3. apply the transaction with zxid 1 and check that it succeeded
		// 4. apply the transaction with zxid 2 and check that it yields an error, as the version didn't match
		String nodePath = "/abcdefg";
		MWZooKeeperImpl state = newImplWithNode(nodePath);
		MWZooKeeperResponse readResult = state.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		int version;
		try {
			version = readResult.getStat().getVersion();
		} catch (MWZooKeeperException ignore) {
			throw new AssertionError("Failed to get version for node " + nodePath);
		}
		// Disallow use of wildcard version number -1
		assertTrue(version >= 0,"Node version must be a positive number");

		MWZooKeeperRequest setRequest1 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest1.setVersion(version);
		setRequest1.setData(new byte[] {41});
		MWZooKeeperTxn set1Txn = state.processWriteRequest(setRequest1, 2);

		MWZooKeeperRequest setRequest2 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest2.setVersion(version);
		setRequest2.setData(new byte[] {42});
		MWZooKeeperTxn set2Txn = state.processWriteRequest(setRequest2, 3);

		MWZooKeeperResponse set1Response = state.applyTxn(set1Txn, 2);
		assertNoException(set1Response, "First conditional set request must succeed");
		checkData(nodePath, state, (byte) 41);

		MWZooKeeperResponse set2Response = state.applyTxn(set2Txn, 3);
		assertTrue(isResultException(set2Response), "Second conditional set request must fail");
		checkData(nodePath, state, (byte) 41);
	}

	void testSetReplication() {
		// leader: process(set(a,41,version=-1))=1, process(set(a,42,version=-1))=2
		// follower: apply(1) == ok, apply(2) == ok

		// Detailed explanation:
		// on the leader replica
		// 1. process an unconditional set request for node "a" to "41" and generate a transaction with zxid 1
		// 2. process an unconditional set request for node "a" to "42" and generate a transaction with zxid 2
		// on a follower replica
		// 3. apply the transaction with zxid 1 and check that it succeeded
		// 4. apply the transaction with zxid 2 and check that it succeeded
		String nodePath = "/abcdefg";
		MWZooKeeperImpl leaderState = newImplWithNode(nodePath);

		MWZooKeeperRequest setRequest1 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest1.setData(new byte[] {41});
		MWZooKeeperTxn set1Txn = leaderState.processWriteRequest(setRequest1, 2);

		MWZooKeeperRequest setRequest2 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest2.setData(new byte[] {42});
		MWZooKeeperTxn set2Txn = leaderState.processWriteRequest(setRequest2, 3);

		MWZooKeeperImpl followerState = newImplWithNode(nodePath);
		MWZooKeeperResponse set1Response = followerState.applyTxn(copy(set1Txn), 2);
		assertNoException(set1Response, "Set request must succeed");

		MWZooKeeperResponse set2Response = followerState.applyTxn(copy(set2Txn), 3);
		assertNoException(set2Response, "Set request must succeed");

		checkData(nodePath, followerState, (byte) 42);
	}

	void testPassiveReplication() {
		// This can catch a few variants of active replication
		// Leader a: process(create(a))=1, apply(1), process(create(a))=2(error)
		// Leader b: process(create(b))=1b
		// Follower: apply(1b) == ok, apply(2) == error

		// Detailed explanation:
		// on the leader replica
		// 1. process a request to create node "a" to generate a transaction and assign it zxid 1
		// 2. apply the transaction with zxid 1
		// 3. process a request to create node "a" to generate a transaction and assign it zxid 2.
		//    This the transaction must be an error transaction
		// on a alternative leader replica
		// 4b. process a request to create node "b" to generate a transaction and assign it zxid 1(b)
		// on a follower replica
		// 5. apply the transaction with zxid 1b and check that it succeeded
		// 6. apply the (error) transaction with zxid 2 and check that it returns an error
		String nodePath = "/abcdefg";
		MWZooKeeperImpl leaderState = newImplWithNode(nodePath);

		// This request must fail and create an error transaction
		MWZooKeeperRequest errorRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, nodePath);
		errorRequest.setData(new byte[] {'4', '2'});
		MWZooKeeperTxn errorTxn = leaderState.processWriteRequest(errorRequest, 2);
		MWZooKeeperResponse errorResponse = leaderState.applyTxn(errorTxn, 2);
		assertTrue(isResultException(errorResponse),"Duplicate create request must fail");
		MWZooKeeperException initialError = getResponseException(errorResponse);

		String nodePathB = "/abcdefgB";
		MWZooKeeperImpl leaderBState = newImpl();
		MWZooKeeperRequest createBRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, nodePathB);
		createBRequest.setData(new byte[]{'4', '2', 'b'});
		MWZooKeeperTxn createBTxn = leaderBState.processWriteRequest(createBRequest, 1);

		MWZooKeeperImpl followerState = newImpl();
		MWZooKeeperResponse createResponse = followerState.applyTxn(copy(createBTxn), 1);
		assertNoException(createResponse, "Create request must succeed");

		errorResponse = followerState.applyTxn(copy(errorTxn), 2);
		assertTrue(isResultException(errorResponse), "Error checks must already happen at the leader");

		MWZooKeeperException replicatedError = getResponseException(errorResponse);
		assertTrue(initialError != null && replicatedError != null, "Internal error");
		assertTrue(initialError.toString().equals(replicatedError.toString()),
				"Error message changed unexpectedly");
	}

	void testPassiveReplicationWithPendingTransactions() {
		// Leader: process(create(a))=1
		// Follower1: read(a) -> err
		// Leader: apply(1)
		// Follower1: apply(1), read(a) -> ok (version=0)
		// Follower2: process(set(a,42,version=0))=2
		// Follower1: read(a) -> ok (still version=0, previous data)
		// Follower2: apply(2)
		// Follower1: apply(2), read(a) -> ok (version=1, new data)

		String nodePath = "/testNode";

		MWZooKeeperImpl leaderState = newImpl();
		MWZooKeeperRequest createRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, nodePath);
		createRequest.setData(new byte[] {40});
		MWZooKeeperTxn createTxn = leaderState.processWriteRequest(createRequest, 1);

		MWZooKeeperImpl follower1State = newImpl();
		MWZooKeeperResponse readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertTrue(isResultException(readResult), "Follower must not see unapplied transaction");

		MWZooKeeperResponse leaderApplyResponse = leaderState.applyTxn(createTxn, 1);
		assertNoException(leaderApplyResponse, "Leader apply must succeed");

		MWZooKeeperResponse follower1ApplyResponse = follower1State.applyTxn(copy(createTxn), 1);
		assertNoException(follower1ApplyResponse, "Follower1 apply must succeed");

		readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower1 must read node after apply");
		checkData(nodePath, follower1State, (byte) 40);
		try {
			assertTrue(readResult.getStat().getVersion() == 0, "Initial version must be 0");
		} catch (MWZooKeeperException e) {
			throw new AssertionError("Failed to get stat");
		}

		MWZooKeeperImpl follower2State = newImpl();
		follower2State.applyTxn(copy(createTxn), 1);
		MWZooKeeperRequest setRequest = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest.setVersion(0);
		setRequest.setData(new byte[] {42});
		MWZooKeeperTxn setTxn = follower2State.processWriteRequest(setRequest, 2);

		readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower1 must still read old version");
		checkData(nodePath, follower1State, (byte) 40);
		try {
			assertTrue(readResult.getStat().getVersion() == 0, "Version must still be 0");
		} catch (MWZooKeeperException e) {
			throw new AssertionError("Failed to get stat");
		}

		MWZooKeeperResponse follower2ApplyResponse = follower2State.applyTxn(setTxn, 2);
		assertNoException(follower2ApplyResponse, "Follower2 apply must succeed");

		MWZooKeeperResponse follower1ApplySetResponse = follower1State.applyTxn(copy(setTxn), 2);
		assertNoException(follower1ApplySetResponse, "Follower1 apply set must succeed");

		readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower1 must read updated node");
		checkData(nodePath, follower1State, (byte) 42);
		try {
			assertTrue(readResult.getStat().getVersion() == 1, "Version must now be 1");
		} catch (MWZooKeeperException e) {
			throw new AssertionError("Failed to get stat");
		}
	}

	void testMultiplePendingTransactionsSameVersion() {
		// Leader: process(create(a,data=10))=1, apply(1)
		// Follower1: apply(1), read(a) -> ok (version=0, data=10)
		// Follower2: apply(1)
		// Leader: process(set(a,data=20,version=0))=2, process(set(a,data=30,version=0))=3, process(set(a,data=40,version=0))=4
		// Follower1: read(a) -> ok (still version=0, data=10 - no pending transactions applied)
		// Leader: apply(2), apply(3), apply(4)
		// Follower1: apply(2), read(a) -> ok (version=1, data=20)
		// Follower1: apply(3), read(a) -> ok (version=1, data=20 - txn3 fails due to version mismatch)
		// Follower1: apply(4), read(a) -> ok (version=1, data=20 - txn4 fails due to version mismatch)
		// Follower2: apply(2), apply(3), apply(4), read(a) -> ok (version=1, data=20)

		String nodePath = "/multiPending";

		MWZooKeeperImpl leaderState = newImpl();
		MWZooKeeperRequest createRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, nodePath);
		createRequest.setData(new byte[] {10});
		MWZooKeeperTxn createTxn = leaderState.processWriteRequest(createRequest, 1);
		leaderState.applyTxn(createTxn, 1);

		MWZooKeeperImpl follower1State = newImpl();
		follower1State.applyTxn(copy(createTxn), 1);
		MWZooKeeperResponse readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower1 must read created node");
		checkData(nodePath, follower1State, (byte) 10);

		MWZooKeeperImpl follower2State = newImpl();
		follower2State.applyTxn(copy(createTxn), 1);

		MWZooKeeperRequest setRequest2 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest2.setVersion(0);
		setRequest2.setData(new byte[] {20});
		MWZooKeeperTxn setTxn2 = leaderState.processWriteRequest(setRequest2, 2);

		MWZooKeeperRequest setRequest3 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest3.setVersion(0);
		setRequest3.setData(new byte[] {30});
		MWZooKeeperTxn setTxn3 = leaderState.processWriteRequest(setRequest3, 3);

		MWZooKeeperRequest setRequest4 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest4.setVersion(0);
		setRequest4.setData(new byte[] {40});
		MWZooKeeperTxn setTxn4 = leaderState.processWriteRequest(setRequest4, 4);

		readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower1 must still read old version");
		checkData(nodePath, follower1State, (byte) 10);

		leaderState.applyTxn(setTxn2, 2);
		leaderState.applyTxn(setTxn3, 3);
		leaderState.applyTxn(setTxn4, 4);

		MWZooKeeperResponse apply2Response = follower1State.applyTxn(copy(setTxn2), 2);
		assertNoException(apply2Response, "First set must succeed");
		readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower1 must read updated node");
		checkData(nodePath, follower1State, (byte) 20);
		try {
			assertTrue(readResult.getStat().getVersion() == 1, "Version must be 1");
		} catch (MWZooKeeperException e) {
			throw new AssertionError("Failed to get stat");
		}

		MWZooKeeperResponse apply3Response = follower1State.applyTxn(copy(setTxn3), 3);
		assertTrue(isResultException(apply3Response), "Second set must fail due to version mismatch");
		checkData(nodePath, follower1State, (byte) 20);

		MWZooKeeperResponse apply4Response = follower1State.applyTxn(copy(setTxn4), 4);
		assertTrue(isResultException(apply4Response), "Third set must fail due to version mismatch");
		checkData(nodePath, follower1State, (byte) 20);

		follower2State.applyTxn(copy(setTxn2), 2);
		follower2State.applyTxn(copy(setTxn3), 3);
		follower2State.applyTxn(copy(setTxn4), 4);
		checkData(nodePath, follower2State, (byte) 20);
		readResult = follower2State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		try {
			assertTrue(readResult.getStat().getVersion() == 1, "Follower2 version must be 1");
		} catch (MWZooKeeperException e) {
			throw new AssertionError("Failed to get stat");
		}
	}

	void testOutOfOrderApplyWithMultiplePending() {
		// Leader: process(create(a,data=5))=1, apply(1)
		// Follower1: apply(1)
		// Leader: process(set(a,data=15,version=0))=2, process(set(a,data=25,version=1))=3
		// Leader: apply(2), apply(3)
		// Follower1: read(a) -> ok (version=0, data=5 - no pending applied yet)
		// Follower2: apply(1), apply(3), read(a) -> err (txn3 fails, version mismatch)
		// Follower2: apply(2), read(a) -> ok (version=1, data=15)
		// Follower1: apply(2), apply(3), read(a) -> ok (version=2, data=25)
		// Leader: process(delete(a,version=2))=4, process(delete(a,version=2))=5
		// Leader: apply(4), apply(5)
		// Follower1: apply(4), read(a) -> err (node deleted)
		// Follower1: apply(5), read(a) -> err (second delete fails but node still deleted)
		// Follower2: apply(3), apply(4), apply(5), read(a) -> err

		String nodePath = "/outOfOrder";

		MWZooKeeperImpl leaderState = newImpl();
		MWZooKeeperRequest createRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, nodePath);
		createRequest.setData(new byte[] {5});
		MWZooKeeperTxn createTxn = leaderState.processWriteRequest(createRequest, 1);
		leaderState.applyTxn(createTxn, 1);

		MWZooKeeperImpl follower1State = newImpl();
		follower1State.applyTxn(copy(createTxn), 1);

		MWZooKeeperRequest setRequest2 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest2.setVersion(0);
		setRequest2.setData(new byte[] {15});
		MWZooKeeperTxn setTxn2 = leaderState.processWriteRequest(setRequest2, 2);

		MWZooKeeperRequest setRequest3 = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, nodePath);
		setRequest3.setVersion(1);
		setRequest3.setData(new byte[] {25});
		MWZooKeeperTxn setTxn3 = leaderState.processWriteRequest(setRequest3, 3);

		leaderState.applyTxn(setTxn2, 2);
		leaderState.applyTxn(setTxn3, 3);

		MWZooKeeperResponse readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower1 must read original version");
		checkData(nodePath, follower1State, (byte) 5);
		try {
			assertTrue(readResult.getStat().getVersion() == 0, "Version must be 0");
		} catch (MWZooKeeperException e) {
			throw new AssertionError("Failed to get stat");
		}

		MWZooKeeperImpl follower2State = newImpl();
		follower2State.applyTxn(copy(createTxn), 1);
		MWZooKeeperResponse apply3Response = follower2State.applyTxn(copy(setTxn3), 3);
		assertTrue(isResultException(apply3Response), "Out-of-order apply must fail");
		checkData(nodePath, follower2State, (byte) 5);

		follower2State.applyTxn(copy(setTxn2), 2);
		readResult = follower2State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower2 must read after applying txn2");
		checkData(nodePath, follower2State, (byte) 15);
		try {
			assertTrue(readResult.getStat().getVersion() == 1, "Version must be 1");
		} catch (MWZooKeeperException e) {
			throw new AssertionError("Failed to get stat");
		}

		follower1State.applyTxn(copy(setTxn2), 2);
		follower1State.applyTxn(copy(setTxn3), 3);
		readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertNoException(readResult, "Follower1 must read after both applies");
		checkData(nodePath, follower1State, (byte) 25);
		try {
			assertTrue(readResult.getStat().getVersion() == 1, "Version must be 1");
		} catch (MWZooKeeperException e) {
			throw new AssertionError("Failed to get stat");
		}

		MWZooKeeperRequest deleteRequest4 = new MWZooKeeperRequest(MWZooKeeperOperation.DELETE, nodePath);
		deleteRequest4.setVersion(1);
		MWZooKeeperTxn deleteTxn4 = leaderState.processWriteRequest(deleteRequest4, 4);

		MWZooKeeperRequest deleteRequest5 = new MWZooKeeperRequest(MWZooKeeperOperation.DELETE, nodePath);
		deleteRequest5.setVersion(1);
		MWZooKeeperTxn deleteTxn5 = leaderState.processWriteRequest(deleteRequest5, 5);

		leaderState.applyTxn(deleteTxn4, 4);
		leaderState.applyTxn(deleteTxn5, 5);

		follower1State.applyTxn(copy(deleteTxn4), 4);
		readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertTrue(isResultException(readResult), "Node must be deleted");

		MWZooKeeperResponse apply5Response = follower1State.applyTxn(copy(deleteTxn5), 5);
		assertTrue(isResultException(apply5Response), "Second delete must fail");
		readResult = follower1State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertTrue(isResultException(readResult), "Node must still be deleted");

		follower2State.applyTxn(copy(setTxn3), 3);
		follower2State.applyTxn(copy(deleteTxn4), 4);
		follower2State.applyTxn(copy(deleteTxn5), 5);
		readResult = follower2State.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		assertTrue(isResultException(readResult), "Follower2 node must be deleted");
	}

	void testEphemeralNodeCreationAndValidation() {
		// Leader: process(create(a,ephemeral=true))=1 (path ends with "/")
		// Leader: apply(1) -> err (ephemeral nodes must be leaf nodes)
		// Leader: process(create(b,ephemeral=true))=2 (valid leaf path)
		// Leader: apply(2) -> ok
		// Follower: apply(2), read(b) -> ok
		// Leader: process(create(b/child))=3 (trying to create child under ephemeral)
		// Leader: apply(3) -> err (ephemeral nodes cannot have children)
		// Follower: apply(3) -> err (ephemeral nodes cannot have children)

		String invalidEphemeralPath = "/ephemeralDir/";
		String validEphemeralPath = "/ephemeralLeaf";
		UUID clientId = UUID.randomUUID();

		MWZooKeeperImpl leaderState = newImpl();

		MWZooKeeperRequest invalidCreateRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, invalidEphemeralPath);
		invalidCreateRequest.setData(new byte[] {1});
		invalidCreateRequest.setEphemeral(true);
		invalidCreateRequest.setEphemeralId(clientId);
		MWZooKeeperTxn invalidTxn = leaderState.processWriteRequest(invalidCreateRequest, 1);

		MWZooKeeperResponse invalidApplyResponse = leaderState.applyTxn(invalidTxn, 1);
		assertTrue(isResultException(invalidApplyResponse), "Ephemeral node with path ending in '/' must fail");

		MWZooKeeperRequest validCreateRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, validEphemeralPath);
		validCreateRequest.setData(new byte[] {2});
		validCreateRequest.setEphemeral(true);
		validCreateRequest.setEphemeralId(clientId);
		MWZooKeeperTxn validTxn = leaderState.processWriteRequest(validCreateRequest, 2);

		MWZooKeeperResponse validApplyResponse = leaderState.applyTxn(validTxn, 2);
		assertNoException(validApplyResponse, "Valid ephemeral leaf node must succeed");

		MWZooKeeperResponse readResult = leaderState.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, validEphemeralPath));
		assertNoException(readResult, "Ephemeral node must be readable");
		checkData(validEphemeralPath, leaderState, (byte) 2);

		MWZooKeeperImpl followerState = newImpl();
		followerState.applyTxn(copy(validTxn), 2);
		readResult = followerState.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, validEphemeralPath));
		assertNoException(readResult, "Follower must read ephemeral node");
		checkData(validEphemeralPath, followerState, (byte) 2);

		String childPath = validEphemeralPath + "/child";
		MWZooKeeperRequest childCreateRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, childPath);
		childCreateRequest.setData(new byte[] {3});
		MWZooKeeperTxn childTxn = leaderState.processWriteRequest(childCreateRequest, 3);

		MWZooKeeperResponse childApplyResponse = leaderState.applyTxn(childTxn, 3);
		assertTrue(isResultException(childApplyResponse), "Creating child under ephemeral node must fail");

		readResult = leaderState.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, childPath));
		assertTrue(isResultException(readResult), "Child node must not exist");

		MWZooKeeperResponse followerChildApplyResponse = followerState.applyTxn(copy(childTxn), 3);
		assertTrue(isResultException(followerChildApplyResponse), "Follower: Creating child under ephemeral node must fail");

		readResult = followerState.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, childPath));
		assertTrue(isResultException(readResult), "Follower: Child node must not exist");
	}

	void testEphemeralNodeAtomicDeletion() {
		// Leader: process(create(a,ephemeral=true))=1, apply(1)
		// Leader: process(DELETE_EPHEMERAL(a))=2 (ephemeral cleanup initiated)
		// Leader: process(set(a))=3 (attempt to modify during cleanup)
		// Leader: apply(3) -> err (operations blocked during ephemeral cleanup)
		// Leader: process(create(a))=4 (attempt to recreate during cleanup)
		// Leader: apply(4) -> err (operations blocked during ephemeral cleanup)
		// Leader: process(get(a))=5 (attempt to read during cleanup)
		// Leader: read(a) -> err (operations blocked during ephemeral cleanup)
		// Leader: apply(2) (cleanup completed)
		// Leader: read(a) -> err (node deleted)
		// Follower: apply(1), apply(2), apply(3), read(a) -> err

		String ephemeralPath = "/ephemeralNode";
		UUID clientId = UUID.randomUUID();

		MWZooKeeperImpl leaderState = newImpl();
		MWZooKeeperRequest createRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, ephemeralPath);
		createRequest.setData(new byte[] {10});
		createRequest.setEphemeral(true);
		createRequest.setEphemeralId(clientId);
		MWZooKeeperTxn createTxn = leaderState.processWriteRequest(createRequest, 1);
		leaderState.applyTxn(createTxn, 1);

		MWZooKeeperResponse readResult = leaderState.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, ephemeralPath));
		assertNoException(readResult, "Ephemeral node must be readable before cleanup");
		checkData(ephemeralPath, leaderState, (byte) 10);

		MWZooKeeperRequest deleteEphemeralRequest = new MWZooKeeperRequest(MWZooKeeperOperation.DELETE_EPHEMERAL, ephemeralPath);
		deleteEphemeralRequest.setEphemeralId(clientId);
		MWZooKeeperTxn deleteEphemeralTxn = leaderState.processWriteRequest(deleteEphemeralRequest, 2);

		MWZooKeeperRequest setRequest = new MWZooKeeperRequest(MWZooKeeperOperation.SET_DATA, ephemeralPath);
		setRequest.setData(new byte[] {20});
		MWZooKeeperTxn setTxn = leaderState.processWriteRequest(setRequest, 3);

		MWZooKeeperResponse setApplyResponse = leaderState.applyTxn(setTxn, 3);
		assertTrue(isResultException(setApplyResponse), "Set during ephemeral cleanup must fail");

		MWZooKeeperRequest recreateRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, ephemeralPath);
		recreateRequest.setData(new byte[] {30});
		MWZooKeeperTxn recreateTxn = leaderState.processWriteRequest(recreateRequest, 4);

		MWZooKeeperResponse recreateApplyResponse = leaderState.applyTxn(recreateTxn, 4);
		assertTrue(isResultException(recreateApplyResponse), "Create during ephemeral cleanup must fail");

		readResult = leaderState.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, ephemeralPath));
		assertTrue(isResultException(readResult), "Read during ephemeral cleanup must fail");

		MWZooKeeperResponse deleteApplyResponse = leaderState.applyTxn(deleteEphemeralTxn, 2);
		assertNoException(deleteApplyResponse, "Ephemeral cleanup must succeed");

		readResult = leaderState.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, ephemeralPath));
		assertTrue(isResultException(readResult), "Node must be deleted after cleanup");

		MWZooKeeperImpl followerState = newImpl();
		followerState.applyTxn(copy(createTxn), 1);
		followerState.applyTxn(copy(deleteEphemeralTxn), 2);
		followerState.applyTxn(copy(setTxn), 3);
		readResult = followerState.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, ephemeralPath));
		assertTrue(isResultException(readResult), "Follower node must be deleted after cleanup");
	}


	// Helper methods

	private MWZooKeeperImpl newImplWithNode(String nodePath) {
		MWZooKeeperImpl state = newImpl();
		MWZooKeeperRequest createRequest = new MWZooKeeperRequest(MWZooKeeperOperation.CREATE, nodePath);
		createRequest.setData(new byte[]{'4','2','d','e','f','a','u','l','t'});
		MWZooKeeperTxn createTxn = state.processWriteRequest(createRequest, 1);
		MWZooKeeperResponse createResponse = state.applyTxn(createTxn, 1);
		assertNoException(createResponse, "Create request must succeed");
		return state;
	}

	private void assertTrue(boolean flag, String message) {
		if (!flag) throw new AssertionError(message);
	}

	private void assertNoException(MWZooKeeperResponse result, String message) {
		if (isResultException(result)) {
			throw new AssertionError(message + "\nReturned error: " + getResponseException(result));
		}
	}

	private MWZooKeeperException getResponseException(MWZooKeeperResponse result) {
		try {
			result.getData();
			return null;
		} catch(MWZooKeeperException e) {
			return e;
		}
	}

	private boolean isResultException(MWZooKeeperResponse result) {
		return getResponseException(result) != null;
	}

	private void checkData(String nodePath, MWZooKeeperImpl state, byte data) {
		MWZooKeeperResponse readResult = state.processReadRequest(
				new MWZooKeeperRequest(MWZooKeeperOperation.GET_DATA, nodePath));
		try {
			assertTrue(readResult.getData().length == 1
					&& readResult.getData()[0] == data, "Read wrong data");
		} catch (MWZooKeeperException ignore) {
			throw new AssertionError("Failed to get data for node " + nodePath);
		}
	}

	private MWZooKeeperTxn copy(MWZooKeeperTxn txn) {
		try {
			ByteArrayOutputStream baos = new ByteArrayOutputStream();
			ObjectOutputStream oos = new ObjectOutputStream(baos);
			oos.writeObject(txn);
			oos.close();
			ByteArrayInputStream bais = new ByteArrayInputStream(baos.toByteArray());
			ObjectInputStream ois = new ObjectInputStream(bais);
			return (MWZooKeeperTxn) ois.readObject();
		} catch (IOException | ClassNotFoundException e) {
			throw new AssertionError("Serialization error: ", e);
		}
	}
}
