const [action, image, namespace] = process.argv.slice(2);
const digestReference = /^[a-z0-9][a-z0-9.-]*(?::[0-9]+)?\/[a-z0-9]+(?:[._/-][a-z0-9]+)*@sha256:[a-f0-9]{64}$/;
const label = /^[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?$/;
if (!['baseline-legacy', 'migrate'].includes(action) || !digestReference.test(image ?? '') || !label.test(namespace ?? '')) {
    console.error('Usage: node migration-job.mjs baseline-legacy|migrate APPROVED_BUNDLE@sha256:DIGEST NAMESPACE');
    process.exit(2);
}
const setting = (name, resource, key, secret) => ({
    name, valueFrom: {[secret ? 'secretKeyRef' : 'configMapKeyRef']: {name: resource, key}}
});
const job = {
    apiVersion: 'batch/v1',
    kind: 'Job',
    metadata: {generateName: 'smartseat-' + action + '-', namespace},
    spec: {
        backoffLimit: 0,
        activeDeadlineSeconds: 300,
        template: {
            spec: {
                automountServiceAccountToken: false,
                restartPolicy: 'Never',
                imagePullSecrets: [{name: 'smartseat-registry'}],
                securityContext: {runAsNonRoot: true, runAsUser: 10001, seccompProfile: {type: 'RuntimeDefault'}},
                containers: [{
                    name: 'migration',
                    image,
                    args: [action],
                    securityContext: {allowPrivilegeEscalation: false, capabilities: {drop: ['ALL']}},
                    env: [
                        setting('SMARTSEAT_DB_URL', 'smartseat-runtime', 'db-url', false),
                        setting('SMARTSEAT_MIGRATION_USER', 'smartseat-migration', 'username', true),
                        setting('SMARTSEAT_MIGRATION_PASSWORD', 'smartseat-migration', 'password', true)
                    ]
                }]
            }
        }
    }
};
process.stdout.write(JSON.stringify(job) + '\n');
