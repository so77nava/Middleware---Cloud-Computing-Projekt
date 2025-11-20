# MWDFS - Formal System Specification

## 1. System Overview

MWDFS (Middleware Distributed File System) is a simplified implementation of the Hadoop Distributed File System (HDFS) architecture. The system separates content storage from metadata management:

- **Namenode Server**: Central coordinator that manages file metadata and coordinates data distribution across datanodes
- **Datanode Servers**: Store actual data blocks
- **Client**: Command-line interface for interacting with the distributed file system

### Key Concepts

- **Block**: Fixed-size data unit of 1 MiB (2^20 bytes). The last block of a file may be smaller.
- **Block ID**: Unique identifier for each data block. Must contain only alphanumeric characters and hyphens.
- **Lease**: Time-based exclusive write lock on a file to prevent concurrent modifications.
- **Metadata**: File information including name, size, and block locations.

---

## 2. Namenode Server API

**Base URL**: `http://<server>/namenode`  
**Port**: 60998  
**Implementation Class**: `mw.namenode.MWNameNode`

### 2.1 List All Files

**Endpoint**: `GET /namenode`

**Description**: Retrieve a list of all files stored in the distributed file system.

**Request**:
- Method: GET
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK
- Content-Type: application/json
- Body: Array of file summaries

```json
[
  {
    "name": "file1.txt",
    "size": 2097152,
    "dateCreated": "2024-01-15T14:30:45.123456Z",
    "lastModified": "2024-01-15T15:45:30.987654Z"
  },
  {
    "name": "file2.dat",
    "size": 524288,
    "dateCreated": "2024-01-14T10:20:30.123456Z",
    "lastModified": "2024-01-14T10:20:30.123456Z"
  }
]
```

**Error Responses**:
- None specific

---

### 2.2 Get File Metadata

**Endpoint**: `GET /namenode/{filename}`

**Description**: Retrieve detailed metadata for a specific file, including block locations.

**Request**:
- Method: GET
- Path Parameters:
  - `filename`: Name of the file
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK
- Content-Type: application/json
- Body: File metadata object

```json
{
  "name": "file1.txt",
  "size": 3145728,
  "blocks": [
    {
      "blockId": "550e8400-e29b-41d4-a716-446655440000",
      "locations": [
        "192.168.1.10:60999",
        "192.168.1.11:60999"
      ]
    },
    {
      "blockId": "550e8400-e29b-41d4-a716-446655440001",
      "locations": [
        "192.168.1.11:60999",
        "192.168.1.12:60999"
      ]
    },
    {
      "blockId": "550e8400-e29b-41d4-a716-446655440002",
      "locations": [
        "192.168.1.12:60999",
        "192.168.1.10:60999"
      ]
    }
  ]
}
```

**Notes**:
- The `blocks` array is ordered sequentially
- Each block has a `blockId` (UUID) and `locations` array (list of "host:port" strings)
- Multiple locations per block indicate replication
- Lease information is NOT included in the response

**Error Responses**:
- 404 Not Found: File does not exist

---

### 2.3 Acquire Lease

**Endpoint**: `POST /namenode/{filename}/lock`

**Description**: Request an exclusive write lease on a file. If the file doesn't exist, it will be created.

**Request**:
- Method: POST
- Path Parameters:
  - `filename`: Name of the file
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK
- Content-Type: application/json
- Body: Lease information

```json
{
  "leaseId": "550e8400-e29b-41d4-a716-446655440000",
  "expiresAt": "2024-01-15T14:31:45.123456Z"
}
```

**Notes**:
- `leaseId` is a UUID string
- `expiresAt` is an ISO-8601 timestamp in UTC (Instant serialized as string)

**Behavior**:
- If file doesn't exist: Creates new file and grants lease
- If file exists and is unlocked: Grants lease
- If file exists and is locked: Returns error
- Lease has a time limit after which it automatically expires

**Error Responses**:
- 409 Conflict: File is already locked by another client

---

### 2.4 Renew Lease

**Endpoint**: `POST /namenode/{filename}/lock`

**Description**: Extend the expiration time of an existing lease.

**Request**:
- Method: POST
- Path Parameters:
  - `filename`: Name of the file
- Query Parameters:
  - `leaseId`: The UUID of the lease to renew
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK
- Content-Type: application/json
- Body: Updated lease information

```json
{
  "leaseId": "550e8400-e29b-41d4-a716-446655440000",
  "expiresAt": "2024-01-15T14:31:45.123456Z"
}
```

**Notes**:
- Same endpoint as acquire lease (`POST /namenode/{filename}/lock`)
- Differentiated by presence of `leaseId` query parameter
- Implementation should handle both acquire (no leaseId) and renew (with leaseId) in single endpoint

**Error Responses**:
- 403 Forbidden: Invalid lease ID
- 409 Conflict: Lease has expired or file is locked by another client

---

### 2.5 Release Lease

**Endpoint**: `POST /namenode/{filename}/unlock`

**Description**: Explicitly release a lease before its expiration time.

**Request**:
- Method: POST
- Path Parameters:
  - `filename`: Name of the file
- Query Parameters:
  - `leaseId`: The UUID of the lease to release
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK
- Body: None or confirmation message

**Error Responses**:
- 403 Forbidden: Invalid lease ID

---

### 2.6 Allocate Block

**Endpoint**: `POST /namenode/{filename}/alloc`

**Description**: Request allocation of a new data block for a file. The namenode assigns a unique block ID and selects a datanode for storage. This operation does NOT modify file metadata.

**Request**:
- Method: POST
- Path Parameters:
  - `filename`: Name of the file
- Query Parameters:
  - `replicationFactor` (optional): Number of datanodes to allocate (default: 1)
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK
- Content-Type: application/json
- Body: Block allocation information

```json
{
  "blockId": "550e8400-e29b-41d4-a716-446655440000",
  "locations": [
    "192.168.1.10:60999",
    "192.168.1.11:60999"
  ]
}
```

**Behavior**:
- Generates unique block ID (UUID)
- Selects datanodes from available pool (random selection with shuffle)
- Replication factor is capped at the number of available datanodes
- Does NOT add block to file metadata (must be committed separately)

**Error Responses**:
- 404 Not Found: File does not exist
- 503 Service Unavailable: No datanodes available

**Notes**:
- Available datanodes are retrieved from registry at startup
- Block ID format: UUID string
- Multiple locations in response indicate where block should be replicated

---

### 2.7 Commit Metadata Update

**Endpoint**: `POST /namenode/{filename}/commit`

**Description**: Update file metadata including size and block list. Requires valid lease.

**Request**:
- Method: POST
- Path Parameters:
  - `filename`: Name of the file
- Headers: Content-Type: application/json
- Body: Metadata update

```json
{
  "leaseId": "550e8400-e29b-41d4-a716-446655440000",
  "size": 3145728,
  "blocks": [
    {
      "blockId": "550e8400-e29b-41d4-a716-446655440001",
      "locations": [
        "192.168.1.10:60999",
        "192.168.1.11:60999"
      ]
    }
  ]
}
```

**Behavior**:
- Validates lease ID
- Updates file size (can only increase)
- Appends new blocks to existing block list
- All metadata except filename can be modified

**Response**:
- Status: 200 OK
- Body: None or confirmation message

**Error Responses**:
- 403 Forbidden: Invalid or expired lease ID
- 404 Not Found: File does not exist
- 400 Bad Request: Invalid metadata format

---

### 2.8 Delete File

**Endpoint**: `DELETE /namenode/{filename}`

**Description**: Remove a file and its metadata from the namenode. Does NOT delete blocks from datanodes.

**Request**:
- Method: DELETE
- Path Parameters:
  - `filename`: Name of the file
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK or 204 No Content
- Body: None

**Behavior**:
- File must NOT have an active lease
- Uses server-side synchronization to prevent race conditions
- Only removes metadata; blocks remain on datanodes

**Error Responses**:
- 404 Not Found: File does not exist
- 409 Conflict: File is currently locked

---

### 2.9 State Persistence (Optional)

**Description**: The namenode can optionally persist its state to survive crashes and restarts.

**Requirements**:
- All file metadata must be persistently stored
- Changes must be written to disk before responding to client
- Use `FileChannel.force()` to ensure data is physically written
- Efficient incremental updates (don't rewrite entire state on each change)
- On startup, restore all metadata from persistent storage
- Handle lease expiration correctly after restart

---

## 3. Datanode Server API

**Base URL**: `http://<server>/datablock`  
**Implementation**: Provided as pre-built JAR (`mwdatanode.jar`)  
**Main Class**: `mw.datanode.MWDataNode`

### 3.1 List All Blocks

**Endpoint**: `GET /datablock`

**Description**: Retrieve a list of all block IDs stored on this datanode.

**Request**:
- Method: GET
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK
- Content-Type: application/json
- Body: Array of block IDs

```json
[
  "block-001",
  "block-002",
  "block-003"
]
```

---

### 3.2 Download Block

**Endpoint**: `GET /datablock/{blockId}`

**Description**: Retrieve the content of a specific data block.

**Request**:
- Method: GET
- Path Parameters:
  - `blockId`: Unique identifier of the block
- Headers: None required
- Body: None

**Response**:
- Status: 200 OK
- Content-Type: application/octet-stream
- Body: Raw binary data (byte array)

**Error Responses**:
- 404 Not Found: Block does not exist on this datanode
- 400 Bad Request: Invalid block ID format

---

### 3.3 Upload/Append Block

**Endpoint**: `POST /datablock/{blockId}`

**Description**: Create a new block or append data to an existing block.

**Request**:
- Method: POST
- Path Parameters:
  - `blockId`: Unique identifier of the block
- Headers: Content-Type: application/octet-stream
- Body: Raw binary data (byte array)

**Response**:
- Status: 200 OK or 201 Created
- Body: None or confirmation message

**Behavior**:
- If block doesn't exist: Creates new block with provided data
- If block exists: Appends data to existing block

**Block ID Validation**:
- Must contain only: a-z, A-Z, 0-9, and hyphen (-)
- Any other characters result in error

**Size Constraints**:
- Maximum block size: 1 MiB (1048576 bytes = 2^20 bytes)
- Exceeding this limit results in error

**Error Responses**:
- 400 Bad Request: Invalid block ID format (contains illegal characters)
- 413 Payload Too Large: Block size would exceed 1 MiB limit

---

## 4. Client Operations

**Implementation Class**: `mw.dfsclient.MWDFSClient`  
**Interface**: Command-line interface

### File Operation Model

MWDFS follows an **append-only** model similar to HDFS:

- **No Separate Write/Modify Command**: There is no `write()` or `modify()` operation
- **Upload for All Writing**: The `upload` command handles both:
  - Creating new files
  - Appending to existing files (by acquiring lease and adding new blocks)
- **Read-Only After Commit**: Once blocks are committed, they cannot be modified
- **No Random Access Writes**: Cannot overwrite or modify specific portions of a file
- **No Truncate**: Cannot reduce file size or remove blocks from middle of file

This design simplifies consistency management and is suitable for write-once-read-many workloads typical in big data processing.

### 4.1 List Files

**Command**: `list`

**Description**: Display all files in the distributed file system with their sizes.

**Implementation Flow**:
1. Send GET request to `http://<namenode>/namenode`
2. Parse response to get list of files
3. Display file names and sizes to user

**Example Output**:
```
file1.txt    3145728 bytes
file2.dat    524288 bytes
```

---

### 4.2 Upload File

**Command**: `upload <local-filename>`

**Description**: Upload a local file to the distributed file system by splitting it into blocks. This operation can be used to create a new file or append to an existing file.

**Use Cases**:
- **Create New File**: Upload to a non-existent filename creates a new file
- **Append to Existing File**: Upload to an existing filename appends blocks to that file (requires acquiring lease)

**Implementation Flow**:

1. **Acquire Lease**:
   - POST to `http://<namenode>/namenode/{filename}/lock`
   - If file doesn't exist, it will be created automatically
   - Store lease ID for later use
   - Start background thread to renew lease periodically

2. **For Each Block**:
   - Read 1 MiB chunk from local file (last block may be smaller)
   
   - **Allocate Block**:
     - POST to `http://<namenode>/namenode/{filename}/alloc`
     - Receive block ID and datanode location
   
   - **Upload Block**:
     - POST data to `http://<datanode>/datablock/{blockId}`
     - Verify successful upload
   
   - **Commit Metadata**:
     - POST to `http://<namenode>/namenode/{filename}/commit`
     - Include: lease ID, updated file size, new block info
     - Blocks are appended to existing block list

3. **Release Lease**:
   - POST to `http://<namenode>/namenode/{filename}/unlock`
   - Stop lease renewal thread

**File Modification Model**:
- **Append-Only**: Files can only be extended by adding new blocks at the end
- **No In-Place Modification**: Existing blocks cannot be modified or overwritten
- **No Random Write**: Cannot write to middle of file or replace specific blocks

**Error Handling**:
- If any step fails, attempt to release lease
- If datanode upload fails, may retry or abort
- Ensure lease is always released to prevent deadlock

**Block Size**: 
- Standard blocks: 1 MiB (1048576 bytes)
- Last block: Remaining file size (may be smaller)

---

### 4.3 Download File

**Command**: `download <filename>`

**Description**: Download a file from the distributed file system and reconstruct it locally.

**Implementation Flow**:

1. **Get Metadata**:
   - GET from `http://<namenode>/namenode/{filename}`
   - Parse response to get block list

2. **For Each Block** (in order):
   - Extract block ID and datanode location
   - GET from `http://<datanode>/datablock/{blockId}`
   - Append received data to local file

3. **Verify**:
   - Check that total downloaded size matches metadata size
   - Optionally compute checksum

**Error Handling**:
- If block download fails, report error to user
- Optional (with replication): Try alternative datanodes

**Output**:
- Creates local file with same name as remote file
- Preserves binary content exactly

---

### 4.4 Remove File

**Command**: `remove <filename>`

**Description**: Delete a file from the distributed file system.

**Implementation Flow**:

1. **Delete Metadata**:
   - DELETE to `http://<namenode>/namenode/{filename}`
   - Namenode removes metadata if file is not locked

**Notes**:
- Only removes metadata from namenode
- Blocks remain on datanodes (garbage collection not implemented)
- File must not have active lease

**Error Handling**:
- 404 Not Found: File doesn't exist
- 409 Conflict: File is currently locked

---

### 4.5 Helper Methods

#### uploadBlock(datanodeHost, datanodePort, blockId, data)

**Description**: Upload a byte array to a specific datanode.

**Parameters**:
- `datanodeHost`: Hostname or IP of datanode
- `datanodePort`: Port number of datanode
- `blockId`: Unique block identifier
- `data`: Byte array to upload

**Implementation**:
- POST data to `http://<datanodeHost>:<datanodePort>/datablock/{blockId}`
- Content-Type: application/octet-stream
- Body: Raw bytes

**Returns**: Success/failure indicator

---

#### downloadBlock(datanodeHost, datanodePort, blockId)

**Description**: Download a block from a specific datanode.

**Parameters**:
- `datanodeHost`: Hostname or IP of datanode
- `datanodePort`: Port number of datanode
- `blockId`: Unique block identifier

**Implementation**:
- GET from `http://<datanodeHost>:<datanodePort>/datablock/{blockId}`
- Read response body as byte array

**Returns**: Byte array containing block data

---

## 5. Data Flow Examples

### 5.1 Upload File Flow

```
Client                  Namenode                Datanode
  |                        |                        |
  |--POST /file1/lock----->|                        |
  |<---leaseId-------------|                        |
  |                        |                        |
  |--POST /file1/alloc---->|                        |
  |<---block-001,DN1-------|                        |
  |                        |                        |
  |--POST /datablock/block-001----------------->    |
  |<---200 OK----------------------------------    |
  |                        |                        |
  |--POST /file1/commit--->|                        |
  |   (leaseId, size,      |                        |
  |    block-001 @ DN1)    |                        |
  |<---200 OK--------------|                        |
  |                        |                        |
  |--POST /file1/alloc---->|                        |
  |<---block-002,DN2-------|                        |
  |                        |                        |
  | (repeat for all blocks)                         |
  |                        |                        |
  |--POST /file1/unlock--->|                        |
  |<---200 OK--------------|                        |
```

### 5.2 Download File Flow

```
Client                  Namenode                Datanode
  |                        |                        |
  |--GET /file1----------->|                        |
  |<---metadata------------|                        |
  |   (size, blocks list)  |                        |
  |                        |                        |
  |--GET /datablock/block-001------------------>    |
  |<---block data---------------------------------  |
  |                        |                        |
  |--GET /datablock/block-002------------------>    |
  |<---block data---------------------------------  |
  |                        |                        |
  | (repeat for all blocks)                         |
```

### 5.3 List Files Flow

```
Client                  Namenode
  |                        |
  |--GET /namenode-------->|
  |<---file list-----------|
```

### 5.4 Delete File Flow

```
Client                  Namenode
  |                        |
  |--DELETE /file1-------->|
  |  (checks no lease)     |
  |<---200 OK--------------|
```

---

## 6. Concurrency and Consistency

### 6.1 Lease Mechanism

**Purpose**: Prevent concurrent write access that could lead to inconsistent state.

**Properties**:
- **Exclusive**: Only one client can hold a lease on a file at any time
- **Time-Limited**: Leases automatically expire after a timeout period
- **Renewable**: Client can extend lease before expiration
- **Explicit Release**: Client should release lease when done

**Implementation Requirements**:
- Namenode maintains lease state per file
- Lease includes: lease ID, expiration timestamp, holder identification
- Server-side time management (no additional threads required)
- Check expiration on each operation

### 6.2 File Operations

**Lock-Free Operations**:
- List files (GET /namenode)
- Get metadata (GET /namenode/{filename})
- Download blocks (GET operations)

**Lease-Required Operations**:
- Block allocation (POST /namenode/{filename}/alloc) - optional requirement
- Metadata commit (POST /namenode/{filename}/commit) - requires lease validation

**Conflict Prevention**:
- DELETE operations must check for active lease
- Use synchronization on namenode for delete operations
- Metadata updates validated against lease ID

---

## 7. Replication (Optional Extension)

### 7.1 Overview

To provide fault tolerance, blocks can be replicated across multiple datanodes.

### 7.2 Namenode Changes

**Metadata Structure**:
- Each block can have multiple datanode locations
- Replication factor stored per file

**Block Allocation**:
- Allocate block returns multiple datanodes
- Number of datanodes equals replication factor

**API Extension**:
```json
{
  "blockId": "550e8400-e29b-41d4-a716-446655440005",
  "locations": [
    "192.168.1.10:60999",
    "192.168.1.11:60999",
    "192.168.1.12:60999"
  ]
}
```

### 7.3 Client Changes

**Upload**:
- Specify replication factor when creating file
- Upload block to all allocated datanodes
- All replicas must succeed before committing metadata

**Download**:
- Try primary datanode first
- On failure, try alternative replicas
- Report error only if all replicas fail

---

## 8. Error Handling

### 8.1 HTTP Status Codes

| Code | Meaning | Usage |
|------|---------|-------|
| 200 | OK | Successful operation |
| 201 | Created | Resource created |
| 204 | No Content | Successful delete |
| 400 | Bad Request | Invalid block ID or malformed request |
| 403 | Forbidden | Invalid or expired lease |
| 404 | Not Found | File or block doesn't exist |
| 409 | Conflict | File locked or concurrent modification |
| 413 | Payload Too Large | Block exceeds size limit |
| 503 | Service Unavailable | No datanodes available |

### 8.2 Client Error Handling

**Network Errors**:
- Retry with exponential backoff
- Report error after maximum retries

**Lease Errors**:
- Always release lease in finally block
- Handle lease expiration gracefully

**Partial Failures**:
- On upload failure: clean up acquired resources
- On download failure: remove partial local file

---

## 9. Implementation Notes

### 9.1 Technologies

- **REST Framework**: JAX-RS (Jersey)
- **HTTP Server**: Grizzly HTTP server
- **Port**: 60998 (Namenode), variable (Datanodes)
- **Data Format**: JSON for metadata, binary for blocks

### 9.2 Block ID Generation

- Format: Alphanumeric characters and hyphens only
- Must be globally unique
- Suggested format: `block-<uuid>` or `block-<timestamp>-<counter>`

### 9.3 Datanode Selection

- Simple round-robin across available datanodes
- Or random selection
- Advanced: Consider datanode load, capacity, network topology

### 9.4 File Verification

- Use checksums (e.g., SHA-256) to verify file integrity
- Compare checksums after download: `shasum <filename>`

---

## 10. Summary

This specification defines a distributed file system with:

- **Namenode**: Centralized metadata management with lease-based concurrency control
- **Datanodes**: Distributed block storage with simple REST API
- **Client**: Command-line tool orchestrating file operations across the system

**Key Features**:
- Flat namespace (no directories)
- Fixed 1 MiB block size
- Time-based exclusive write leases
- Direct client-to-datanode data transfer
- Optional replication for fault tolerance
- Optional state persistence

**Architecture Benefits**:
- Scalable: Datanodes don't become bottlenecks
- Simple: Clear separation of concerns
- Fault-tolerant (with replication): Survives datanode failures
- Consistent: Lease mechanism prevents concurrent modifications

