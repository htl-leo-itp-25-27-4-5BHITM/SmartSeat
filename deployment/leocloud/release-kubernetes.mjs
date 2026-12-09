import {readFileSync} from 'node:fs';
import {request} from 'node:https';
import {setTimeout as delay} from 'node:timers/promises';

const serviceAccount = '/var/run/secrets/kubernetes.io/serviceaccount/';

export function appRollout(namespace) {
    const ca = readFileSync(serviceAccount + 'ca.crt');
    const path = '/apis/apps/v1/namespaces/' + encodeURIComponent(namespace) + '/deployments/smartseat-app';

    function api(method, patch) {
        return new Promise((resolve, reject) => {
            const req = request({
                hostname: 'kubernetes.default.svc',
                port: 443,
                path,
                method,
                ca,
                timeout: 5000,
                headers: {
                    Authorization: 'Bearer ' + readFileSync(serviceAccount + 'token', 'utf8').trim(),
                    ...(patch && {'Content-Type': 'application/json-patch+json'})
                }
            }, response => {
                if (response.statusCode !== 200) {
                    response.resume();
                    reject(new Error('Deployment API returned HTTP ' + response.statusCode));
                    return;
                }
                const chunks = [];
                response.on('data', chunk => chunks.push(chunk));
                response.on('error', reject);
                response.on('end', () => {
                    try { resolve(JSON.parse(Buffer.concat(chunks).toString())); }
                    catch (error) { reject(error); }
                });
            });
            req.on('timeout', () => req.destroy(new Error('Deployment API timed out')));
            req.on('error', reject);
            req.end(patch ? JSON.stringify(patch) : undefined);
        });
    }

    function container(deployment) {
        const containers = deployment.spec.template.spec.containers;
        const index = containers.findIndex(entry => entry.name === 'app');
        if (deployment.spec.replicas !== 1 || deployment.spec.strategy.type !== 'Recreate' || index !== 0 || containers.length !== 1) {
            throw new Error('Production deployment must have one app container and use Recreate');
        }
        return containers[index];
    }

    return async (image, previous) => {
        let deployment = await api('GET');
        const current = container(deployment).image;
        if (current !== image) {
            if (current !== previous) throw new Error('Deployment image changed outside the release executor');
            deployment = await api('PATCH', [
                {op: 'test', path: '/metadata/resourceVersion', value: deployment.metadata.resourceVersion},
                {op: 'test', path: '/spec/template/spec/containers/0/name', value: 'app'},
                {op: 'replace', path: '/spec/template/spec/containers/0/image', value: image}
            ]);
        }
        const generation = deployment.metadata.generation;
        const until = Date.now() + 120_000;
        while (Date.now() < until) {
            deployment = await api('GET');
            if (container(deployment).image !== image || deployment.metadata.generation !== generation) {
                throw new Error('Deployment changed during rollout');
            }
            const status = deployment.status ?? {};
            if (status.observedGeneration >= generation && status.updatedReplicas === 1
                    && status.readyReplicas === 1 && status.availableReplicas === 1 && status.replicas === 1) return;
            await delay(1000);
        }
        const failure = new Error('App did not become ready after the image update');
        failure.rolloutFailed = true;
        throw failure;
    };
}
