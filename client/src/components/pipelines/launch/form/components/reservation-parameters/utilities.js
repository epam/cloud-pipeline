import {
  getParameterValue,
  isReservationRequestParameter
} from '../../utilities/parameter-utilities';
import {
  CP_CAP_REQUESTS_CPU,
  CP_CAP_REQUESTS_GPU,
  CP_CAP_REQUESTS_RAM,
  CP_CAP_POOL_ID,
  CP_CAP_RESCHEDULE_RUN
} from '../../utilities/parameters';
import capacityBlocks from '../../../../../../models/cluster/capacity-blocks';
import {getPoolRunDiskSize} from '../../../../../../models/cluster/capacity-blocks/utilities';
import InstanceTypes from '../../../../../../models/utils/InstanceTypes';
import {ClusterNodeResources} from '../../../../../../models/cluster/NodeResources';

const instanceTypesRequest = new InstanceTypes();

export function readReservationParameters (parameters = {}) {
  const cpu = getParameterValue(parameters, CP_CAP_REQUESTS_CPU);
  const ram = getParameterValue(parameters, CP_CAP_REQUESTS_RAM);
  const gpu = getParameterValue(parameters, CP_CAP_REQUESTS_GPU);
  const asNumber = (o) => {
    if (typeof o === 'number') {
      return o;
    }
    if (typeof o === 'string' && !Number.isNaN(Number(o))) {
      return Number(o);
    }
    return 0;
  };
  return {
    cpu: asNumber(cpu),
    gpu: asNumber(gpu),
    ram: asNumber(ram)
  };
}

// Puts the CPU/RAM/GPU requests into `parameters`, the way `readReservationParameters` reads them.
export function writeReservationParameters (parameters = {}, reservationParameters = {}) {
  const {cpu = 0, ram = 0, gpu = 0} = reservationParameters || {};
  const result = {...(parameters || {})};
  [[CP_CAP_REQUESTS_CPU, cpu], [CP_CAP_REQUESTS_RAM, ram], [CP_CAP_REQUESTS_GPU, gpu]]
    .forEach(([name, value]) => {
      if (value > 0) {
        result[name] = {value: String(value)};
      } else {
        delete result[name];
      }
    });
  return result;
}

export function reservationParametersDiffer (a, b) {
  const {
    cpu: aCpu = 0,
    gpu: aGpu = 0,
    ram: aRam = 0
  } = a || {};
  const {
    cpu: bCpu = 0,
    gpu: bGpu = 0,
    ram: bRam = 0
  } = b || {};
  return aCpu !== bCpu || aGpu !== bGpu || aRam !== bRam;
}

// Only an explicitly chosen pool (an encoded `pool:<id>` node-type
// selection) has a config. A plain instance type launches without one, even
// where a pool backs that type: picking the plain type means not reserved.
export async function getReservationParametersConfig (poolId) {
  // Loaded even with no pool chosen: telling a pool's `additionalParameters`
  // apart from the run's own, to strip them from a plain launch, reads it.
  await capacityBlocks.load();
  if (poolId === undefined || poolId === null) {
    return undefined;
  }
  const pool = (capacityBlocks.pools || []).find((aPool) => aPool && aPool.id === poolId);
  return pool && pool.launchConfig ? pool.launchConfig : undefined;
}

export async function getInstanceResources (config) {
  const {
    kubeAssignPolicy
  } = config || {};
  const {
    selector
  } = kubeAssignPolicy || {};
  const {
    label,
    value
  } = selector || {};
  if (!label || !value) {
    return [];
  }
  const req = new ClusterNodeResources();
  await req.send({[label]: value});
  if (req.error) {
    throw new Error(req.error);
  }
  return req.value || [];
}

export async function getInstanceType (instanceType) {
  if (!instanceType) {
    return undefined;
  }
  try {
    await instanceTypesRequest.fetchIfNeededOrWait();
    const values = instanceTypesRequest.value || [];
    return values.find((o) => o.name.toLowerCase() === instanceType.toLowerCase());
  } catch {
    return undefined;
  }
}

export const DEFAULT_RAM_REQUESTS_UNIT = 'GiB';
export const DEFAULT_RAM_REQUESTS_STEP = 1;

export function getInstanceResourcesRestrictions (
  options
) {
  const {
    config,
    instanceType: instanceTypeObj
  } = options || {};
  if (!config) {
    return {
      cpu: [0, 0],
      ram: [0, 0],
      gpu: [0, 0]
    };
  }
  let {
    gpu: maxGpu = Infinity,
    memory: maxRamRaw = Infinity,
    vcpu: maxCpu = Infinity
  } = instanceTypeObj || {};
  let {
    cpuRequestsReserved: cpuReserved = 1,
    gpuRequestsReserved: gpuReserved = 0,
    ramRequestsReserved: ramReservedRaw = 1,
    ramRequestsUnit = DEFAULT_RAM_REQUESTS_UNIT
  } = config;
  const ramReserved = parseRAMRequest(ramReservedRaw, ramRequestsUnit);
  // RAM is held in bytes, so its smallest request is one step of the unit, not 1.
  const ramStep = parseRAMRequest(DEFAULT_RAM_REQUESTS_STEP, ramRequestsUnit);
  let maxRam = Number.isFinite(maxRamRaw)
    ? parseRAMRequest(maxRamRaw, ramRequestsUnit)
    : maxRamRaw;
  const subReserved = (value, reserved, floor = 1) =>
    Number.isFinite(value) && Number.isFinite(reserved)
      ? Math.max(floor, value - reserved)
      : value;
  maxCpu = subReserved(maxCpu, cpuReserved);
  maxGpu = subReserved(maxGpu, gpuReserved);
  // A floor of 1 here would be one byte: with no RAM left over, nothing is requested.
  maxRam = subReserved(maxRam, ramReserved, 0);
  return {
    cpu: [Math.min(1, maxCpu), maxCpu],
    gpu: [Math.min(1, maxGpu), maxGpu],
    ram: [Math.min(ramStep, maxRam), maxRam]
  };
}

export function correctReservationParameters (
  parameters,
  options
) {
  const {
    config
  } = options || {};
  if (!config) {
    return {
      cpu: 0,
      ram: 0,
      gpu: 0
    };
  }
  let {
    cpuRequestsEnabled: cpuEnabled = false,
    gpuRequestsEnabled: gpuEnabled = false,
    ramRequestsEnabled: ramEnabled = false
  } = config;
  let {
    cpu = 1,
    gpu = 1,
    ram = 1
  } = parameters || {};
  const {
    cpu: cpuRange = [],
    gpu: gpuRange = [],
    ram: ramRange = []
  } = getInstanceResourcesRestrictions(options);
  const [cpuMin, cpuMax] = cpuRange;
  const [gpuMin, gpuMax] = gpuRange;
  const [ramMin, ramMax] = ramRange;
  cpu = Math.min(cpuMax, Math.max(cpuMin, cpu));
  gpu = Math.min(gpuMax, Math.max(gpuMin, gpu));
  ram = Math.min(ramMax, Math.max(ramMin, ram));
  cpuEnabled = cpuEnabled && cpu > 0;
  gpuEnabled = gpuEnabled && gpu > 0;
  ramEnabled = ramEnabled && ram > 0;
  return {
    cpu: cpuEnabled ? cpu : 0,
    ram: ramEnabled ? ram : 0,
    gpu: gpuEnabled ? gpu : 0
  };
}

export async function buildLaunchParametersFromReservationParameters (
  reservationParameters,
  instanceType,
  parameters = {},
  options = {}
) {
  const {
    poolId
  } = options || {};
  const [
    instanceTypeObj = {},
    cfg
  ] = await Promise.all([
    getInstanceType(instanceType),
    getReservationParametersConfig(poolId)
  ]);
  const result = {...(parameters || {})};
  for (const key of Object.keys(result || {})) {
    try {
      if (
        isReservationRequestParameter(key) ||
        [CP_CAP_REQUESTS_CPU, CP_CAP_REQUESTS_RAM, CP_CAP_REQUESTS_GPU].includes(key)) {
        delete result[key];
      }
    } catch (error) {
      console.warn(`error removing parameter ${key} from payload`, error);
    }
  }
  // A pool launch carries the pool id; a plain launch carries none.
  delete result[CP_CAP_POOL_ID];
  if (poolId !== undefined && poolId !== null) {
    result[CP_CAP_POOL_ID] = {value: String(poolId)};
  }
  if (!cfg) {
    return {
      parameters: result
    };
  }
  let {
    cpuRequestsEnabled: cpuEnabled = false,
    gpuRequestsEnabled: gpuEnabled = false,
    ramRequestsEnabled: ramEnabled = false
  } = cfg;
  const {
    cpu = 1,
    gpu = 1,
    ram = 1
  } = correctReservationParameters(
    reservationParameters,
    {config: cfg, instanceType: instanceTypeObj}
  );
  cpuEnabled = cpuEnabled && cpu > 0;
  gpuEnabled = gpuEnabled && gpu > 0;
  ramEnabled = ramEnabled && ram > 0;
  if (cpuEnabled) {
    result[CP_CAP_REQUESTS_CPU] = {value: String(cpu)};
  }
  if (gpuEnabled) {
    result[CP_CAP_REQUESTS_GPU] = {value: String(gpu)};
  }
  if (ramEnabled) {
    result[CP_CAP_REQUESTS_RAM] = {value: String(ram)};
  }
  return {parameters: result};
}

export async function ensureValidReservationParametersForLaunchPayloads (payloads) {
  const reservationRequests = await Promise.all(
    payloads.map((p) => buildLaunchParametersFromReservationParameters(
      readReservationParameters(p.params),
      p.instanceType,
      p.params,
      // `capacityBlockPoolId` is the chosen pool, if any.
      {poolId: p.capacityBlockPoolId}
    ))
  );
  for (let i = 0; i < reservationRequests.length; i++) {
    const {
      parameters: appliedReservationParameters
    } = reservationRequests[i];
    payloads[i].params = appliedReservationParameters;
    if (payloads[i].capacityBlockPoolId) {
      // A run on a pool takes the pool's own instance type. An empty list rather than no field:
      // without the field, the API takes the default configuration's fallback types.
      payloads[i].fallbackInstanceTypes = [];
      const pool = (capacityBlocks.pools || [])
        .find((aPool) => aPool && aPool.id === payloads[i].capacityBlockPoolId);
      payloads[i].hddSize = getPoolRunDiskSize(pool, payloads[i].hddSize);
      // A pool lives in one region. Left unset, the API falls back to a preference.
      payloads[i].params = {
        ...payloads[i].params,
        [CP_CAP_RESCHEDULE_RUN]: {type: 'boolean', value: false}
      };
    } else if (
      Array.isArray(payloads[i].fallbackInstanceTypes) &&
      payloads[i].fallbackInstanceTypes.length === 0
    ) {
      // The list set above for a pool that the launch confirmation dialog has since replaced.
      delete payloads[i].fallbackInstanceTypes;
    }
    // A launch form field, removed before the request.
    delete payloads[i].capacityBlockPoolId;
  }
}

const binaryUnits = {
  Ki: 1024,
  Mi: 1024 ** 2,
  Gi: 1024 ** 3,
  Ti: 1024 ** 4,
  Pi: 1024 ** 5,
  Ei: 1024 ** 6
};

const binaryUnitsSorted = Object.entries(binaryUnits)
  .sort((a, b) => b[1] - a[1]);

const decimalUnits = {
  K: 1000,
  k: 1000,
  m: 0.001,
  M: 1000 ** 2,
  G: 1000 ** 3,
  T: 1000 ** 4,
  P: 1000 ** 5,
  E: 1000 ** 6,
  '': 1
};

const decimalUnitsSorted = Object.entries(decimalUnits)
  .sort((a, b) => b[1] - a[1]);

/**
 * Transforms k8s RAM request (passed as a string) to bytes, i.e. "1.5Gi" -> 1610612736 bytes, etc.
 * @param {string} request
 * @param {string} [defaultUnit]
 * @returns {number}
 */
function transformK8sRAMRequestStringToBytes (request, defaultUnit = DEFAULT_RAM_REQUESTS_UNIT) {
  if (!request) {
    // undefined, null, '' or 0
    return 0;
  }
  if (typeof request === 'number' || !Number.isNaN(Number(request))) {
    return transformK8sRAMRequestStringToBytes(`${request}${defaultUnit}`);
  }
  const validUnits = Object.keys(binaryUnits)
    .concat(Object.keys(decimalUnits))
    .concat('').join('|');
  const regex = new RegExp(`^(.*\\d)\\s*(${validUnits})B?$`);
  const match = request.trim().match(regex);

  // eslint-disable-next-line max-len
  console.assert(match, `Wrong RAM request input "${request}", check https://kubernetes.io/docs/concepts/configuration/manage-resources-containers/#meaning-of-memory`);

  if (!match) {
    return 0;
  }

  const value = parseFloat(match[1]);
  const unit = match[2] || '';

  const multiplier = binaryUnits[unit] || decimalUnits[unit] || 1;

  return Math.max(0, Math.floor(value * multiplier));
}

/**
 * Transforms bytes to K8S RAM request value (string)
 * @param {number} bytes
 * @param {{decimal?: boolean, appendBytesLetter?: boolean, appendSuffix?: boolean; unit?: string}} [options]
 * @returns {string}
 */
export function transformBytesToK8sRAMRequest (bytes, options) {
  const {
    decimal = false,
    appendBytesLetter = false,
    appendSuffix = true,
    unit
  } = options || {};
  if (!bytes || typeof bytes !== 'number' || bytes < 0) {
    return '0';
  }

  const unitCorrected = unit && unit.toLowerCase().endsWith('b') ? unit.slice(0, -1) : unit;

  const decimalUnit = unitCorrected ? decimalUnits[unitCorrected] : undefined;
  const binaryUnit = unitCorrected ? binaryUnits[unitCorrected] : undefined;

  if (decimalUnit || binaryUnit) {
    return transformBytesToK8sRAMUnitRequest(
      bytes,
      {
        unit: appendSuffix ? unit : '',
        factor: decimalUnit || binaryUnit
      }
    );
  }

  const units = decimal ? decimalUnitsSorted : binaryUnitsSorted;

  for (const [suffix, factor] of units) {
    if (bytes >= factor) {
      return transformBytesToK8sRAMUnitRequest(
        bytes,
        {
          unit: appendSuffix ? `${suffix}${appendBytesLetter ? 'B' : ''}` : '',
          factor
        }
      );
    }
  }

  return transformBytesToK8sRAMUnitRequest(
    bytes,
    {
      unit: appendSuffix && appendBytesLetter ? 'B' : ''
    }
  );
}

/**
 * Transforms bytes to K8S RAM request value (string)
 * @param {number} bytes
 * @param {{unit?: string, factor?: number}} [options]
 * @returns {string}
 */
function transformBytesToK8sRAMUnitRequest (bytes, options) {
  const {
    unit = '',
    factor = 1
  } = options || {};
  const value = bytes / factor;
  return `${parseFloat(value.toFixed(2))}${unit}`;
}

// eslint-disable-next-line no-unused-vars
function testTransformK8sRAMRequestStringToBytes () {
  const tests = [
    ['1Ki', 1024],
    ['1Mi', 1024 ** 2],
    ['1Gi', 1024 ** 3],
    ['1Ti', 1024 ** 4],
    ['1Pi', 1024 ** 5],
    ['1Ei', 1024 ** 6],

    ['1K', 1000],
    ['1M', 1000 ** 2],
    ['1G', 1000 ** 3],
    ['1T', 1000 ** 4],
    ['1P', 1000 ** 5],
    ['1E', 1000 ** 6],

    ['1.5Gi', Math.floor(1.5 * 1024 ** 3)],
    ['2.75Mi', Math.floor(2.75 * 1024 ** 2)],
    ['0.5G', Math.floor(0.5 * 1000 ** 3)],
    ['100', 100] // no suffix: treated as bytes
  ];
  const invalidTests = [
    ['400m', 0], // invalid unit — interpreted as 0.4 bytes, but we choose to return 0
    ['1500m', 1],
    ['abc', 0], // invalid string
    ['', 0], // empty string
    [null, 0] // null input
  ];
  console.groupCollapsed('transformK8sRAMRequestStringToBytes test');
  for (const [input, expected] of tests.concat(invalidTests)) {
    const result = transformK8sRAMRequestStringToBytes(input);
    console.log(input, 'expected', expected, 'got', result);
    console.assert(
      result === expected,
      `Failed test transformK8sRAMRequestStringToBytes: ${input} => ${result}, expected ${expected}`
    );
  }
  console.groupEnd();
  const tests2 = [
    ['1Ki', 1024],
    ['1Mi', 1024 ** 2],
    ['1Gi', 1024 ** 3],
    ['1Ti', 1024 ** 4],
    ['1Pi', 1024 ** 5],
    ['1Ei', 1024 ** 6],

    ['1K', 1000],
    ['1M', 1000 ** 2],
    ['1G', 1000 ** 3],
    ['1T', 1000 ** 4],
    ['1P', 1000 ** 5],
    ['1E', 1000 ** 6],

    ['1.5Gi', Math.floor(1.5 * 1024 ** 3)],
    ['2.75Mi', Math.floor(2.75 * 1024 ** 2)],
    ['550M', Math.floor(0.55 * 1000 ** 3)],
    ['100', 100] // no suffix: treated as bytes
  ];
  console.groupCollapsed('transformBytesToK8sRAMRequest test');
  for (const [expected, input] of tests2) {
    const result = transformBytesToK8sRAMRequest(input, {decimal: !expected.includes('i')});
    console.log(input, 'expected', expected, 'got', result);
    console.assert(
      result === expected,
      `Failed test transformBytesToK8sRAMRequest: ${input} => ${result}, expected ${expected}`
    );
  }
  console.groupEnd();
}

/* eslint-disable max-len */
/**
 * Transforms k8s RAM request to bytes,
 * [details](https://kubernetes.io/docs/concepts/configuration/manage-resources-containers/#meaning-of-memory)
 * @param {number|string} request
 * @param {string} [defaultUnit]
 * @returns {number}
 */
/* eslint-enable max-len */
export function parseRAMRequest (request = 0, defaultUnit = DEFAULT_RAM_REQUESTS_UNIT) {
  if (request === undefined || request === null) {
    return 0;
  }
  if (typeof request === 'number' || !Number.isNaN(Number(request))) {
    return transformK8sRAMRequestStringToBytes(`${request}${defaultUnit}`);
  }
  if (typeof request === 'string') {
    return transformK8sRAMRequestStringToBytes(request);
  }
  return 0;
}

export function getNodeAvailability (nodeResources) {
  const {
    total = {},
    used = {}
  } = nodeResources;
  const {
    cpu: totalCPU = 0,
    gpu: totalGPU = 0,
    memory: totalRAM = 0
  } = total || {};
  const {
    cpu: usedCPU = 0,
    gpu: usedGPU = 0,
    memory: usedRAM = 0
  } = used || {};
  const availableCPU = Math.max(0, totalCPU - usedCPU);
  const availableGPU = Math.max(0, totalGPU - usedGPU);
  const availableRAM = Math.max(0, totalRAM - usedRAM);
  return {
    ...(nodeResources || {}),
    available: {
      cpu: availableCPU,
      gpu: availableGPU,
      memory: availableRAM
    }
  };
}

export function getInstanceResourcesAvailability (resources, requests, config) {
  const nodesAvailability = (resources || []).map(getNodeAvailability);
  const {
    cpuRequestsEnabled = false,
    gpuRequestsEnabled = false,
    ramRequestsEnabled = false
  } = config || {};
  const {
    cpu: cpuRequest = 0,
    gpu: gpuRequest = 0,
    ram: ramRequest = 0
  } = requests || {};
  const getNodeScore = (node) => {
    const {
      available = {},
      total = {}
    } = node || {};
    const {
      cpu: cpuAvailable = 0,
      gpu: gpuAvailable = 0,
      memory: ramAvailable = 0
    } = available || {};
    const {
      cpu: cpuTotal = 0,
      gpu: gpuTotal = 0,
      memory: ramTotal = 0
    } = total || {};
    const cpuFits = !cpuRequestsEnabled || cpuAvailable >= cpuRequest;
    const gpuFits = !gpuRequestsEnabled || gpuAvailable >= gpuRequest;
    const ramFits = !ramRequestsEnabled || ramAvailable >= ramRequest;
    const fits = cpuFits && gpuFits && ramFits;
    const maxRequest = {
      cpu: cpuRequestsEnabled ? Math.max(1, (cpuFits ? cpuRequest : cpuAvailable)) : 0,
      gpu: gpuRequestsEnabled ? Math.max(1, (gpuFits ? gpuRequest : gpuAvailable)) : 0,
      ram: ramRequestsEnabled ? Math.max(1, (ramFits ? ramRequest : ramAvailable)) : 0
    };
    /**
     * @param {{total: number; request: number; available: number; fits: boolean}} opts
     * @returns {number} - score: 0 best fit; 1 - worse fit
     */
    const buildScore = (opts) => {
      const {
        request,
        available,
        total,
        fits
      } = opts;
      return (fits ? 0 : 1) + (total > 0 ? Math.abs(available - request) / total : 1);
    };
    const cpuScore = buildScore({
      request: cpuRequest,
      available: cpuAvailable,
      total: cpuTotal,
      fits: cpuFits
    });
    const gpuScore = buildScore({
      request: gpuRequest,
      available: gpuAvailable,
      total: gpuTotal,
      fits: gpuFits
    });
    const ramScore = buildScore({
      request: ramRequest,
      available: ramAvailable,
      total: ramTotal,
      fits: ramFits
    });
    const score = cpuScore + gpuScore + ramScore;
    return {
      ...node,
      score,
      fits,
      fitsDetails: {
        cpu: cpuFits,
        gpu: gpuFits,
        ram: ramFits
      },
      best: maxRequest,
      request: requests,
      enabled: {
        cpu: cpuRequestsEnabled,
        gpu: gpuRequestsEnabled,
        ram: ramRequestsEnabled
      },
      scores: {
        cpu: cpuScore,
        gpu: gpuScore,
        ram: ramScore
      }
    };
  };
  const details = nodesAvailability.map(getNodeScore).sort((a, b) => a.score - b.score);
  const fits = details.filter((o) => o.fits);
  const bestFit = fits.length > 0 ? fits[0] : undefined;
  return {
    nodes: details,
    best: bestFit
  };
}
