import {readFileSync} from 'node:fs';
import {spawnSync} from 'node:child_process';

const [action, context, namespace, image, host, ingressClass] = process.argv.slice(2);
const dnsLabel = '[a-z0-9](?:[a-z0-9-]{0,61}[a-z0-9])?';
const label = new RegExp('^' + dnsLabel + '$');
const dnsName = new RegExp('^' + dnsLabel + '(?:\\.' + dnsLabel + ')*$');
const digestReference = /^[a-z0-9][a-z0-9.-]*(?::[0-9]+)?\/[a-z0-9]+(?:[._/-][a-z0-9]+)*@sha256:[a-f0-9]{64}$/;

if (!['render', 'apply'].includes(action) || !/^[a-zA-Z0-9][a-zA-Z0-9_.:/@-]*$/.test(context ?? '') ||
    !namespace || !label.test(namespace) || !digestReference.test(image ?? '') ||
    !host || host.length > 253 || !dnsName.test(host) || !ingressClass || !dnsName.test(ingressClass)) {
    console.error('Usage: node app.mjs render|apply CONTEXT NAMESPACE REGISTRY/IMAGE@sha256:DIGEST HOST INGRESS_CLASS');
    process.exit(2);
}

const manifest = readFileSync(new URL('./app.yaml', import.meta.url), 'utf8')
    .replaceAll('__NAMESPACE__', namespace)
    .replaceAll('__IMAGE__', image)
    .replaceAll('__HOST__', host)
    .replaceAll('__INGRESS_CLASS__', ingressClass);

if (action === 'render') {
    process.stdout.write(manifest);
} else {
    const result = spawnSync('kubectl', ['--context', context, '--namespace', namespace,
        'apply', '--server-side', '--field-manager=smartseat-bootstrap', '-f', '-'],
    {input: manifest, stdio: ['pipe', 'inherit', 'inherit']});
    if (result.error) console.error(result.error.message);
    process.exitCode = result.status ?? 1;
}
