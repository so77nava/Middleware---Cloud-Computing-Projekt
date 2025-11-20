#!/bin/bash

################################################################################
# NameNode Server Automated Test Script
# This script tests all NameNode REST API endpoints with comprehensive
# error checking, logging, and validation.
################################################################################

# Color codes for output
RED='\033[0;31m'
GREEN='\033[0;32m'
YELLOW='\033[1;33m'
BLUE='\033[0;34m'
NC='\033[0m' # No Color

# Configuration
NAMENODE_URL="http://localhost:60998/namenode"

# Test counters
TOTAL_TESTS=0
PASSED_TESTS=0
FAILED_TESTS=0


################################################################################
# Helper Functions
################################################################################

# Print colored message
print_msg() {
    local color=$1
    local message=$2
    echo -e "${color}${message}${NC}"
}

# Log error
log_error() {
    local test_name=$1
    local message=$2
    print_msg "$RED" "✗ FAILED: $test_name"
    print_msg "$RED" "  Reason: $message"
}

# Log pass
log_pass() {
    local test_name=$1
    local message=$2
    print_msg "$GREEN" "✓ PASSED: $test_name"
}

# Make HTTP request and capture response with status code
make_request() {
    local method=$1
    local url=$2
    local data=$3
    local content_type=${4:-"application/json"}

    if [ -z "$data" ]; then
        # Request without body
        curl -s -w "\n%{http_code}" -X "$method" \
             -H "Content-Type: $content_type" \
             "$url"
    else
        # Request with body
        curl -s -w "\n%{http_code}" -X "$method" \
             -H "Content-Type: $content_type" \
             -d "$data" \
             "$url"
    fi
}

# Run a test
run_test() {
    local test_name=$1
    local method=$2
    local endpoint=$3
    local expected_status=$4
    local data=$5
    local validation_function=$6

    TOTAL_TESTS=$((TOTAL_TESTS + 1))
    print_msg "$BLUE" "\n[Test $TOTAL_TESTS] $test_name"

    # Make the request
    local response=$(make_request "$method" "${NAMENODE_URL}${endpoint}" "$data")

    # Extract status code (last line) and body (everything else)
    local status_code=$(echo "$response" | tail -n 1)
    local body=$(echo "$response" | sed '$d')

    # Check status code
    if [ "$status_code" != "$expected_status" ]; then
        log_error "$test_name" "Expected status $expected_status, got $status_code. Response: $body"
        FAILED_TESTS=$((FAILED_TESTS + 1))
        return 1
    fi

    # Run custom validation if provided
    if [ -n "$validation_function" ]; then
        if ! $validation_function "$body"; then
            log_error "$test_name" "Validation failed. Response: $body"
            FAILED_TESTS=$((FAILED_TESTS + 1))
            return 1
        fi
    fi

    log_pass "$test_name" "Status: $status_code, Response: $body"
    PASSED_TESTS=$((PASSED_TESTS + 1))

    # Store response for use in subsequent tests
    LAST_RESPONSE_BODY="$body"
    LAST_STATUS_CODE="$status_code"

    return 0
}

################################################################################
# Validation Functions
################################################################################

# Validate that response is a JSON array
validate_json_array() {
    local response=$1
    if echo "$response" | grep -q '^\[.*\]$'; then
        return 0
    fi
    return 1
}

# Validate that response contains a specific field
validate_field_exists() {
    local response=$1
    local field=$2
    if echo "$response" | grep -q "\"$field\""; then
        return 0
    fi
    return 1
}

# Validate lease response
validate_lease_response() {
    local response=$1
    if echo "$response" | grep -q '"leaseId"' && echo "$response" | grep -q '"expiresAt"'; then
        return 0
    fi
    return 1
}

# Validate block allocation response
validate_block_allocation() {
    local response=$1
    if echo "$response" | grep -q '"blockId"' && echo "$response" | grep -q '"locations"'; then
        return 0
    fi
    return 1
}

# Validate file metadata response
validate_file_metadata() {
    local response=$1
    if echo "$response" | grep -q '"filename"' && \
       echo "$response" | grep -q '"size"' && \
       echo "$response" | grep -q '"blocks"'; then
        return 0
    fi
    return 1
}

# Extract leaseId from response
extract_lease_id() {
    local response=$1
    echo "$response" | grep -o '"leaseId":"[^"]*"' | cut -d'"' -f4
}

# Extract blockId from response
extract_block_id() {
    local response=$1
    echo "$response" | grep -o '"blockId":"[^"]*"' | cut -d'"' -f4
}

################################################################################
# Test Scenarios
################################################################################

print_msg "$YELLOW" "════════════════════════════════════════════════════════════════"
print_msg "$YELLOW" "  NameNode Server Test Suite"
print_msg "$YELLOW" "  Started at: $(date +'%Y-%m-%d %H:%M:%S')"
print_msg "$YELLOW" "════════════════════════════════════════════════════════════════"

# Test 1: List all files (should be empty initially)
run_test "List all files (empty)" "GET" "" "200" "" "validate_json_array"

# Test 2: Get non-existent file metadata (should fail)
run_test "Get non-existent file metadata" "GET" "/testfile.txt" "404" ""

# Test 3: Acquire lease for new file
run_test "Acquire lease for new file" "POST" "/testfile.txt/lock" "200" "" "validate_lease_response"
LEASE_ID=$(extract_lease_id "$LAST_RESPONSE_BODY")
print_msg "$YELLOW" "  Acquired lease ID: $LEASE_ID"

# Test 4: Try to acquire lease again (should conflict)
run_test "Acquire lease on locked file (conflict)" "POST" "/testfile.txt/lock" "409" ""

# Test 5: Renew lease
if [ -n "$LEASE_ID" ]; then
    run_test "Renew lease" "POST" "/testfile.txt/lock?leaseId=$LEASE_ID" "200" "" "validate_lease_response"
fi

# Test 6: Allocate block with valid lease
run_test "Allocate block" "POST" "/testfile.txt/alloc?replicationFactor=1" "200" "" "validate_block_allocation"
BLOCK_ID=$(extract_block_id "$LAST_RESPONSE_BODY")
print_msg "$YELLOW" "  Allocated block ID: $BLOCK_ID"

# Test 7: Allocate another block
run_test "Allocate second block" "POST" "/testfile.txt/alloc?replicationFactor=2" "200" "" "validate_block_allocation"
BLOCK_ID_2=$(extract_block_id "$LAST_RESPONSE_BODY")
print_msg "$YELLOW" "  Allocated block ID: $BLOCK_ID_2"

# Test 8: Commit metadata
if [ -n "$LEASE_ID" ] && [ -n "$BLOCK_ID" ]; then
    COMMIT_DATA=$(cat <<EOF
{
  "leaseId": "$LEASE_ID",
  "size": 1024,
  "blocks": [
    {
      "blockId": "$BLOCK_ID",
      "locations": ["http://datanode1:8080", "http://datanode2:8080"]
    }
  ]
}
EOF
)
    run_test "Commit metadata" "POST" "/testfile.txt/commit" "200" "$COMMIT_DATA"
fi

# Test 9: Get file metadata
run_test "Get file metadata" "GET" "/testfile.txt" "200" "" "validate_file_metadata"

# Test 10: List all files (should contain our file)
run_test "List all files (with file)" "GET" "" "200" "" "validate_json_array"

# Test 11: Release lease
if [ -n "$LEASE_ID" ]; then
    run_test "Release lease" "POST" "/testfile.txt/unlock?leaseId=$LEASE_ID" "200" ""
fi

# Test 12: Try to commit with released lease (should fail)
if [ -n "$LEASE_ID" ]; then
    COMMIT_DATA_INVALID=$(cat <<EOF
{
  "leaseId": "$LEASE_ID",
  "size": 2048,
  "blocks": []
}
EOF
)
    run_test "Commit with invalid lease (conflict)" "POST" "/testfile.txt/commit" "409" "$COMMIT_DATA_INVALID"
fi

# Test 13: Acquire new lease for deletion test
run_test "Acquire lease for second file" "POST" "/deleteme.txt/lock" "200" "" "validate_lease_response"
LEASE_ID_2=$(extract_lease_id "$LAST_RESPONSE_BODY")

# Test 14: Try to delete file with active lease (should fail)
if [ -n "$LEASE_ID_2" ]; then
    run_test "Delete file with active lease (conflict)" "DELETE" "/deleteme.txt" "409" ""
fi

# Test 15: Release lease and delete file
if [ -n "$LEASE_ID_2" ]; then
    run_test "Release lease for deletion" "POST" "/deleteme.txt/unlock?leaseId=$LEASE_ID_2" "200" ""
    run_test "Delete file" "DELETE" "/deleteme.txt" "204" ""
fi

# Test 16: Verify deleted file is gone
run_test "Get deleted file metadata (not found)" "GET" "/deleteme.txt" "404" ""

# Test 17: Delete testfile.txt
run_test "Delete testfile.txt" "DELETE" "/testfile.txt" "204" ""

# Test 18: Verify testfile.txt is deleted
run_test "Get testfile.txt after deletion (not found)" "GET" "/testfile.txt" "404" ""

# Test 19: Test with invalid lease ID
INVALID_LEASE="00000000-0000-0000-0000-000000000000"
run_test "Renew lease with invalid ID" "POST" "/nonexistent.txt/lock?leaseId=$INVALID_LEASE" "404" ""

# Test 20: Allocate block for non-existent file
run_test "Allocate block for non-existent file" "POST" "/nonexistent.txt/alloc" "404" ""

################################################################################
# Test Summary
################################################################################

print_msg "$YELLOW" "\n════════════════════════════════════════════════════════════════"
print_msg "$YELLOW" "  Test Summary"
print_msg "$YELLOW" "════════════════════════════════════════════════════════════════"

# Calculate success rate
SUCCESS_RATE=0
if [ $TOTAL_TESTS -gt 0 ]; then
    SUCCESS_RATE=$(awk "BEGIN {printf \"%.2f\", ($PASSED_TESTS/$TOTAL_TESTS)*100}")
fi

# Print summary
echo ""
print_msg "$BLUE" "Total Tests:  $TOTAL_TESTS"
print_msg "$GREEN" "Passed:       $PASSED_TESTS"
print_msg "$RED" "Failed:       $FAILED_TESTS"
print_msg "$YELLOW" "Success Rate: ${SUCCESS_RATE}%"
echo ""


print_msg "$YELLOW" "════════════════════════════════════════════════════════════════"

# Exit with appropriate code
if [ $FAILED_TESTS -gt 0 ]; then
    exit 1
else
    exit 0
fi

