#!/bin/zsh

USER="qi74wiqe"
SERVERS=("cip2a7.cip.cs.fau.de" "cip4e0.cip.cs.fau.de" "cip1a0.cip.cs.fau.de")


for SERVER in "${SERVERS[@]}"; do
    ssh "${USER}@${SERVER}" << 'ENDSSH'
        echo "  Searching for MWDataNode processes..."
        PIDS=$(ps aux | grep "mw.datanode.MWDataNode" | grep -v grep | awk '{print $2}')

        if [ -z "${PIDS}" ]; then
            echo "  No MWDataNode service found running"
        else
            echo "  Found MWDataNode process(es): ${PIDS}"
            for PID in ${PIDS}; do
                echo "  Killing process ${PID}..."
                kill ${PID}
            done

            sleep 2

            STILL_RUNNING=$(ps aux | grep "mw.datanode.MWDataNode" | grep -v grep | awk '{print $2}')
            if [ -z "${STILL_RUNNING}" ]; then
                echo "  ✓ MWDataNode service stopped successfully"
            else
                echo "  Process still running, forcing kill..."
                for PID in ${STILL_RUNNING}; do
                    kill -9 ${PID}
                done
                echo "  ✓ MWDataNode service forcefully stopped"
            fi
        fi

        DATA_DIR=~/Desktop/testfiles/
        if [ -d "${DATA_DIR}" ]; then
            echo "  Deleting ${DATA_DIR}..."
            rm -rf "${DATA_DIR}"
        fi
ENDSSH

    if [ $? -eq 0 ]; then
        echo "✓ Completed processing ${SERVER}"
    else
        echo "✗ Failed to process ${SERVER}"
    fi

    echo ""
done

echo "=========================================="
echo "All DataNode services have been stopped"
echo "=========================================="

