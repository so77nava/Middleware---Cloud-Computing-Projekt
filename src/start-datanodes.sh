#!/bin/zsh

USER="qi74wiqe"
SERVERS=("cip2a7.cip.cs.fau.de" "cip4e0.cip.cs.fau.de" "cip1a0.cip.cs.fau.de")



for SERVER in "${SERVERS[@]}"; do
    ssh "${USER}@${SERVER}" << 'ENDSSH'
        SERVER_HOSTNAME=$(hostname --fqdn)
        DATA_DIR=~/Desktop/testfiles/mw/${SERVER_HOSTNAME}
        WORK_DIR=/proj/i4mw/pub/aufgabe3

        if [ ! -d "${DATA_DIR}" ]; then
            echo "Creating ${DATA_DIR}..."
            mkdir -p "${DATA_DIR}"
        fi
        echo "  Changing to work directory: ${WORK_DIR}"
        cd "${WORK_DIR}" || exit 1

        echo "  Starting MWDataNode service..."
        nohup java -cp "mwdatanode.jar:jaxrs-ri-2.45/*:." mw.datanode.MWDataNode -p 38667 "${DATA_DIR}" > ~/datanode.log 2>&1 &

        echo "  DataNode service started with PID: $!"
ENDSSH

    if [ $? -eq 0 ]; then
        echo "✓ DataNode service started  on ${SERVER}"
    else
        echo "✗ Failed to start DataNode service on ${SERVER}"
    fi

    echo ""
done

echo "=========================================="
echo "All DataNode services have been started"
echo "=========================================="

