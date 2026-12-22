import collections
import logging
import os
import queue
import subprocess
import threading
import time

from pykube.config import KubeConfig
from pykube.http import HTTPClient
from pykube.objects import Pod

Host = collections.namedtuple('Host', 'action,name,ip,phase')
CP_KUBE_NAMESPACE = os.getenv("CP_KUBE_NAMESPACE", "default")


def kube_client():
    config = KubeConfig.from_service_account()
    # the api server certificate is not checked: pykube-ng checks it against a cluster's certificate-authority
    cluster = config.doc['clusters'][0]['cluster']
    del cluster['certificate-authority']
    cluster['insecure-skip-tls-verify'] = True
    # a watch idles between events, so the client's default read timeout would keep breaking it
    return HTTPClient(config, timeout=None)


def write_hosts_file(hosts_file, hosts, static_hosts=''):
    # dnsmasq skips dotfiles in a hostsdir, and CoreDNS polls the file, so neither reads a half-written one
    tmp_file = os.path.join(os.path.dirname(hosts_file), '.' + os.path.basename(hosts_file) + '.tmp')
    with open(tmp_file, 'w') as f:
        if static_hosts:
            # a static file often lacks the last newline, which would glue its last line to the first pod
            f.write(static_hosts if static_hosts.endswith('\n') else static_hosts + '\n')
        for host_name in sorted(hosts.keys()):
            f.write(hosts[host_name] + '\t' + host_name + '\n')
    os.replace(tmp_file, hosts_file)


def read_static_hosts(static_hosts_file):
    """Returns the static hosts, '' if there are none, or None if they cannot be read."""
    if not static_hosts_file or not os.path.exists(static_hosts_file):
        return ''
    try:
        with open(static_hosts_file) as f:
            return f.read()
    except OSError as e:
        logging.warning('Static hosts reading from %s has failed: %s', static_hosts_file, e)
        return None


def reload_dnsmasq():
    logging.info('Reloading dnsmasq...')
    process = subprocess.run('dnsmasq_pid=$(pidof dnsmasq);'
                             'if [ "$dnsmasq_pid" ]; then kill -1 "$dnsmasq_pid";'
                             'else echo "dnsmasq process was not found."; exit 1;'
                             'fi',
                             shell=True,
                             stdout=subprocess.PIPE,
                             stderr=subprocess.PIPE)
    if process.returncode:
        logging.error('Dnsmasq reloading has failed with %s exit code and the following output:'
                      '\n%s\n%s',
                      process.returncode,
                      process.stdout,
                      process.stderr)


def reload_coredns():
    # the CoreDNS hosts plugin rereads its file on its own, every `reload` interval
    pass


def get_dns_reloader(dns_server, persist_method):
    if dns_server == 'dnsmasq':
        return reload_dnsmasq
    if dns_server == 'coredns':
        if persist_method == 'dir':
            raise RuntimeError('Synchronization persist method dir is not supported for coredns, '
                               'its hosts plugin reads a single file.')
        return reload_coredns
    raise RuntimeError('Synchronization dns server %s is not supported.' % dns_server)


class MultipleFilesHostsManager:

    def __init__(self, hosts_dir):
        self._hosts_dir = hosts_dir

    def add(self, host):
        hosts_file = os.path.join(self._hosts_dir, host.name)
        logging.info('Flushing host %s to %s...', host, hosts_file)
        with open(hosts_file, 'w') as f:
            f.write(host.ip + '\t' + host.name + '\n')

    def remove(self, host):
        hosts_file = os.path.join(self._hosts_dir, host.name)
        logging.info('Flushing host %s to %s...', host, hosts_file)
        if os.path.exists(hosts_file):
            os.remove(hosts_file)

    def flush(self):
        pass

    def refresh(self):
        return False

    def clear(self):
        for item in os.listdir(self._hosts_dir):
            item_path = os.path.join(self._hosts_dir, item)
            if os.path.isfile(item_path):
                os.remove(item_path)


class SingleFileHostsManager:

    def __init__(self, hosts_file):
        self._hosts_file = hosts_file
        self._hosts_to_add = {}
        self._hosts_to_remove = {}

    def add(self, host):
        self._hosts_to_add[host.name] = host.ip
        if host.name in self._hosts_to_remove:
            del self._hosts_to_remove[host.name]

    def remove(self, host):
        self._hosts_to_remove[host.name] = host.ip
        if host.name in self._hosts_to_add:
            del self._hosts_to_add[host.name]

    def flush(self):
        logging.info('Flushing hosts to %s...', self._hosts_file)
        current_hosts = self._read_hosts()
        updated_hosts = self._update_hosts(current_hosts)
        self._write_hosts(updated_hosts)
        self._hosts_to_add = {}
        self._hosts_to_remove = {}

    def refresh(self):
        return False

    def _read_hosts(self):
        if not os.path.exists(self._hosts_file):
            return {}
        with open(self._hosts_file, 'r') as f:
            lines = f.readlines()
        current_hosts = {}
        for line in lines:
            if not line:
                continue
            line_items = line.strip().split('\t')
            if not len(line_items) == 2:
                logging.warning('Skipping badly formatted host record %s...', line)
                continue
            host_ip = line_items[0]
            host_name = line_items[1]
            if not host_ip or not host_name:
                logging.warning('Skipping badly formatted host record %s...', line)
                continue
            current_hosts[host_name] = host_ip
        return current_hosts

    def _update_hosts(self, current_hosts):
        updated_hosts = current_hosts.copy()
        for host_name, host_ip in self._hosts_to_add.items():
            updated_hosts[host_name] = host_ip
        for host_name in self._hosts_to_remove.keys():
            if host_name in updated_hosts:
                del updated_hosts[host_name]
        return updated_hosts

    def _write_hosts(self, current_hosts):
        write_hosts_file(self._hosts_file, current_hosts)

    def clear(self):
        self._write_hosts({})
        self._hosts_to_add = {}
        self._hosts_to_remove = {}


class MemoryToFileHostsManager:

    def __init__(self, hosts_file, static_hosts_file=None):
        self._hosts_file = hosts_file
        self._static_hosts_file = static_hosts_file
        self._static_hosts = ''
        self._hosts = {}
        self._ips = {}

    def add(self, host):
        previous_host_name = self._ips.get(host.ip)
        if previous_host_name:
            del self._hosts[previous_host_name]
            del self._ips[host.ip]
        self._hosts[host.name] = host.ip
        self._ips[host.ip] = host.name

    def remove(self, host):
        previous_host_ip = self._hosts.get(host.name)
        if previous_host_ip:
            del self._hosts[host.name]
            del self._ips[previous_host_ip]

    def flush(self):
        self._write(read_static_hosts(self._static_hosts_file))

    def refresh(self):
        static_hosts = read_static_hosts(self._static_hosts_file)
        if static_hosts is None or static_hosts == self._static_hosts:
            return False
        logging.info('Static hosts %s have changed.', self._static_hosts_file)
        self._write(static_hosts)
        return True

    def _write(self, static_hosts):
        # an unreadable static file keeps the last static hosts written
        static_hosts = self._static_hosts if static_hosts is None else static_hosts
        logging.info('Flushing hosts to %s...', self._hosts_file)
        write_hosts_file(self._hosts_file, self._hosts, static_hosts)
        # remembered only once written, so a failed write is retried by the next refresh
        self._static_hosts = static_hosts

    def clear(self):
        self._hosts.clear()
        self._ips.clear()
        self.flush()


class Watcher(threading.Thread):

    def __init__(self, queue, error_delay):
        threading.Thread.__init__(self, daemon=True)
        self._queue = queue
        self._error_delay = error_delay

    def run(self):
        while True:
            try:
                self._watch()
            except:
                logging.exception('Kubernetes events watching has failed. Trying again in %s seconds.',
                                  self._error_delay)
                time.sleep(self._error_delay)

    def _watch(self):
        for event in self._events_watcher():
            try:
                host = Host(action=event.type,
                            name=event.object.name,
                            ip=event.object.obj.get('status', {}).get('podIP', None),
                            phase=event.object.obj.get('status', {}).get('phase', None))

                logging.debug('Registering event %s...', host)

                if not host.action:
                    logging.debug('Ignoring event %s because event type is missing...', host)
                    continue

                if not host.name:
                    logging.debug('Ignoring event %s because pod name is missing...', host)
                    continue

                if not host.phase:
                    logging.debug('Ignoring event %s because pod phase is missing...', host)
                    continue

                self._queue.put(host)
            except:
                logging.exception('Kubernetes event %s registration has failed.', event)

    def _events_watcher(self):
        watcher = Pod.objects(kube_client(), namespace=CP_KUBE_NAMESPACE) \
            .filter(selector={'type': 'pipeline'}) \
            .watch()
        return watcher


class EventActionHostProcessor:

    def __init__(self, hosts_manager):
        self._hosts_manager = hosts_manager

    def process(self, host):
        if host.action in ['ADDED', 'MODIFIED']:
            if not host.ip:
                logging.debug('Skipping %s because pod ip is missing...', host)
                return
            logging.info('Adding %s...', host)
            self._hosts_manager.add(host)
        elif host.action == 'DELETED':
            logging.info('Deleting %s...', host)
            self._hosts_manager.remove(host)
        else:
            logging.warning('Skipping %s because event action is unsupported...', host)


class PodPhaseHostProcessor:

    def __init__(self, hosts_manager):
        self._hosts_manager = hosts_manager

    def process(self, host):
        if host.action == 'ADDED':
            if not host.ip:
                logging.debug('Skipping %s because pod ip is missing...', host)
                return
            logging.info('Adding %s...', host)
            self._hosts_manager.add(host)
        elif host.action == 'DELETED':
            logging.info('Deleting %s...', host)
            self._hosts_manager.remove(host)
        elif host.action == 'MODIFIED':
            if host.phase in ['Pending', 'Running']:
                if not host.ip:
                    logging.debug('Skipping %s because pod ip is missing...', host)
                    return
                logging.info('Adding %s...', host)
                self._hosts_manager.add(host)
            elif host.phase in ['Succeeded', 'Failed']:
                logging.info('Deleting %s...', host)
                self._hosts_manager.remove(host)
            else:
                logging.warning('Skipping %s because pod phase is unsupported...', host)
        else:
            logging.warning('Skipping %s because event action is unsupported...', host)


class Synchronizer(threading.Thread):

    def __init__(self, queue, hosts_manager, hosts_processor, reload_dns, delay, init_delay, error_delay,
                 refresh_delay):
        threading.Thread.__init__(self, daemon=True)
        self._queue = queue
        self._reload_dns = reload_dns
        self._hosts_manager = hosts_manager
        self._hosts_processor = hosts_processor
        self._delay = delay
        self._init_delay = init_delay
        self._error_delay = error_delay
        self._refresh_delay = refresh_delay

    def run(self):
        self._hosts_manager.clear()
        while True:
            try:
                self._sync()
            except:
                logging.exception('Hosts synchronization has failed. Trying again in %s seconds.',
                                  self._error_delay)
                time.sleep(self._error_delay)

    def _sync(self):
        window = self._init_delay
        while True:
            collected_hosts = self._collect_hosts(window=window)
            if collected_hosts:
                self._sync_hosts(collected_hosts)
                window = self._delay
            elif not self._hosts_manager.refresh():
                continue
            self._reload_dns()

    def _collect_hosts(self, window=0):
        # waiting for pod events is cut every refresh_delay, so the static hosts get checked when no pod changes
        try:
            hosts = [self._queue.get(timeout=self._refresh_delay)]
        except queue.Empty:
            return []
        if window > 0:
            window_deadline = time.monotonic() + window
            while True:
                try:
                    window_timeout = window_deadline - time.monotonic()
                    if window_timeout <= 0:
                        break
                    hosts.append(self._queue.get(timeout=window_timeout))
                except queue.Empty:
                    break
        return hosts

    def _sync_hosts(self, hosts):
        if not hosts:
            return
        logging.info('Processing %s events...', len(hosts))
        for host in hosts:
            try:
                self._hosts_processor.process(host)
            except:
                logging.exception('Event %s processing has failed.', host)
        self._hosts_manager.flush()


if __name__ == '__main__':
    """
    The script listens for kubernetes create, modify and delete pod events,
    automatically updates hosts file and makes the cluster dns server reload it:
    dnsmasq (kube-dns) is signalled, CoreDNS rereads the file itself.
    
    The script should be executed in the same linux namespace where dnsmasq is running,
    or share the hosts file volume with the CoreDNS container.
    Usually this would be a container in a kubernetes dns system pod.
    
    The script is written and tested with python 3.12.
    
    Basic usage:
        
        nohup python sync-hosts.py >sync-hosts.log 2>&1 &
        
    """
    sync_dir = os.getenv('CP_DNSMASQ_SYNC_HOSTS_DIR', '/etc/hosts.d/pods')
    sync_file = os.getenv('CP_DNSMASQ_SYNC_HOSTS_FILE', '/etc/hosts.d/pods/hosts')
    sync_persist_method = os.getenv('CP_DNSMASQ_SYNC_HOSTS_PERSIST_METHOD', 'mem-file')
    sync_mapping_method = os.getenv('CP_DNSMASQ_SYNC_HOSTS_MAPPING_METHOD', 'pod-phase')
    sync_delay = int(os.getenv('CP_DNSMASQ_SYNC_DELAY', '1'))
    sync_init_delay = int(os.getenv('CP_DNSMASQ_SYNC_INIT_DELAY', '1'))
    sync_error_delay = int(os.getenv('CP_DNSMASQ_SYNC_ERROR_DELAY', '10'))
    sync_log_level = os.getenv('CP_DNSMASQ_SYNC_LOG_LEVEL', 'INFO')
    sync_dns_server = os.getenv('CP_DNSMASQ_SYNC_DNS_SERVER', 'dnsmasq')
    sync_static_file = os.getenv('CP_DNSMASQ_SYNC_STATIC_HOSTS_FILE', '')
    sync_refresh_delay = max(1, int(os.getenv('CP_DNSMASQ_SYNC_STATIC_HOSTS_CHECK_DELAY', '5')))

    logging.basicConfig(level=sync_log_level,
                        format='%(asctime)s [%(levelname)s] %(message)s')

    task_queue = queue.Queue()
    watcher = Watcher(task_queue, error_delay=sync_error_delay)

    logging.info('Using dns server: %s', sync_dns_server)
    reload_dns = get_dns_reloader(sync_dns_server, sync_persist_method)

    logging.info('Using persist method: %s', sync_persist_method)
    if sync_static_file and sync_persist_method != 'mem-file':
        raise RuntimeError('Static hosts are supported only for the mem-file persist method.')
    if sync_persist_method == 'dir':
        hosts_manager = MultipleFilesHostsManager(hosts_dir=sync_dir)
    elif sync_persist_method == 'file':
        hosts_manager = SingleFileHostsManager(hosts_file=sync_file)
    elif sync_persist_method == 'mem-file':
        hosts_manager = MemoryToFileHostsManager(hosts_file=sync_file, static_hosts_file=sync_static_file)
    else:
        raise RuntimeError('Synchronization persist method %s is not supported.', sync_persist_method)

    logging.info('Using mapping method: %s', sync_mapping_method)
    if sync_mapping_method == 'event-action':
        hosts_processor = EventActionHostProcessor(hosts_manager=hosts_manager)
    elif sync_mapping_method == 'pod-phase':
        hosts_processor = PodPhaseHostProcessor(hosts_manager=hosts_manager)
    else:
        raise RuntimeError('Synchronization mapping method %s is not supported.', sync_mapping_method)

    synchronizer = Synchronizer(queue=task_queue,
                                hosts_manager=hosts_manager,
                                hosts_processor=hosts_processor,
                                reload_dns=reload_dns,
                                delay=sync_delay,
                                init_delay=sync_init_delay,
                                error_delay=sync_error_delay,
                                refresh_delay=sync_refresh_delay)
    watcher.start()
    synchronizer.start()
    watcher.join()
    synchronizer.join()
