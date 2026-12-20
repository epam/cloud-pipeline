import React, {
  useCallback,
  useEffect,
  useRef,
  useState,
} from 'react';
import PropTypes from 'prop-types';
import classNames from 'classnames';
import {
  Button,
  ConfigProvider,
  Input,
  message,
  Modal,
  Tabs,
  Typography,
} from 'antd';
import StringProperty from './string-property';
import useConfiguration from '../../common/use-configuration';
import BooleanProperty from './boolean-property';
import ipcAction from '../../common/ipc-action';
import ipcResponse from '../../common/ipc-response';
import { useAPIDiagnostics, useWebdavDiagnostics } from './diagnostics/use-diagnostics';
import Diagnostics, { useDiagnosing } from './diagnostics';
import DiagnoseState from './diagnostics/diagnose-state';
import FTPServers from './ftp-servers';
import Divider from './divider';
import AutoUpdateButton from '../auto-update/button';
import './configuration.css';

function onClose() {
  ipcAction('closeConfigurationWindow');
}

async function onSave(configuration) {
  try {
    await ipcResponse('saveConfiguration', configuration);
    onClose();
  } catch (error) {
    message.error(error.message, 5);
  }
}

const DIAGNOSE_PROPERTY_STYLE = { width: 180 };

const AUTH_MODES = {
  automatic: 'automatic',
  manual: 'manual',
};

/**
 * @param {string} token
 * @returns {Date|undefined}
 */
function getTokenExpiration(token) {
  try {
    const payload = token.split('.')[1].replace(/-/g, '+').replace(/_/g, '/');
    const { exp } = JSON.parse(atob(payload));
    return exp ? new Date(exp * 1000) : undefined;
  } catch (_) {
    return undefined;
  }
}

function getSignInStatus(user, password) {
  if (!user || !password) {
    return { text: 'Not signed in' };
  }
  const expiration = getTokenExpiration(password);
  if (expiration && expiration < new Date()) {
    return {
      text: `${user} (the access token expired on ${expiration.toLocaleDateString()})`,
      expired: true,
    };
  }
  return { text: `Signed in as ${user}`, signedIn: true };
}

function Configuration(
  {
    className,
    style,
  },
) {
  const {
    pending,
    configuration,
    createOnChangeCallback,
    onChangeProperty,
  } = useConfiguration();
  const onChangeServer = createOnChangeCallback('server');
  const onChangeAPI = createOnChangeCallback('api');
  const onChangeUser = createOnChangeCallback('user');
  const onChangePassword = createOnChangeCallback('password');
  const onChangeAuthMode = createOnChangeCallback('authMode');
  const onChangeIgnoreCertificateErrors = createOnChangeCallback('ignoreCertificateErrors');
  const onChangeUpdatePermissions = createOnChangeCallback('updatePermissions');
  const onChangeLogsEnabled = createOnChangeCallback('logsEnabled');
  const onSaveCallback = useCallback(() => onSave(configuration), [configuration]);

  const {
    error: apiDiagnosticsError,
    logs: apiDiagnosticsLogs,
    diagnosed: apiDiagnosticsDiagnosed,
    diagnose: diagnoseAPI,
  } = useAPIDiagnostics();

  const {
    error: webdavDiagnosticsError,
    logs: webdavDiagnosticsLogs,
    diagnosed: webdavDiagnosticsDiagnosed,
    diagnose: diagnoseWebdav,
  } = useWebdavDiagnostics();

  const diagnosing = useDiagnosing();

  const [signingIn, setSigningIn] = useState(false);
  const signIn = useCallback(async (api) => {
    setSigningIn(true);
    try {
      const result = await ipcResponse('signIn', {
        api,
        server: configuration?.server,
        ignoreCertificateErrors: configuration?.ignoreCertificateErrors,
      });
      if (result) {
        onChangeProperty('user', result.user);
        onChangeProperty('password', result.password);
        onChangeProperty('server', result.server);
      }
    } catch (error) {
      message.error(error.message, 5);
    } finally {
      setSigningIn(false);
    }
  }, [
    configuration?.server,
    configuration?.ignoreCertificateErrors,
    onChangeProperty,
  ]);
  // undefined - the API Server dialog is closed
  const [apiDraft, setApiDraft] = useState(undefined);
  // the dialog either starts the sign-in (no API Server yet), or only edits the address
  const [apiDialogSignsIn, setApiDialogSignsIn] = useState(false);
  const apiDialogOpen = apiDraft !== undefined;
  const apiInput = useRef(null);
  useEffect(() => {
    if (!apiDialogOpen) {
      return undefined;
    }
    // the Modal ignores autoFocus: it takes the focus itself while it opens
    const timer = setTimeout(() => apiInput.current?.focus(), 300);
    return () => clearTimeout(timer);
  }, [apiDialogOpen]);
  const onSignIn = useCallback(() => {
    const api = (configuration?.api || '').trim();
    if (api) {
      signIn(api);
    } else {
      setApiDialogSignsIn(true);
      setApiDraft('');
    }
  }, [configuration?.api, signIn]);
  const onEditApi = useCallback(() => {
    setApiDialogSignsIn(false);
    setApiDraft(configuration?.api || '');
  }, [configuration?.api]);
  const onConfirmApi = useCallback(() => {
    const api = (apiDraft || '').trim();
    if (!api) {
      return;
    }
    setApiDraft(undefined);
    if (api !== (configuration?.api || '').trim()) {
      onChangeProperty('api', api);
      // the token and the data server of another API are of no use
      onChangeProperty('password', undefined);
      onChangeProperty('server', undefined);
    }
    if (apiDialogSignsIn) {
      signIn(api);
    }
  }, [apiDraft, apiDialogSignsIn, configuration?.api, onChangeProperty, signIn]);
  const onCancelSignIn = useCallback(
    () => ipcResponse('cancelSignIn').catch((error) => message.error(error.message, 5)),
    [],
  );

  const testApi = useCallback(() => diagnoseAPI({
    url: configuration?.api,
    user: configuration?.user,
    password: configuration?.password,
    ignoreCertificateErrors: configuration?.ignoreCertificateErrors,
  }), [
    diagnoseAPI,
    configuration?.api,
    configuration?.user,
    configuration?.password,
    configuration?.ignoreCertificateErrors,
  ]);

  const testWebdav = useCallback(() => diagnoseWebdav({
    url: configuration?.server,
    user: configuration?.user,
    password: configuration?.password,
    ignoreCertificateErrors: configuration?.ignoreCertificateErrors,
  }), [
    diagnoseWebdav,
    configuration?.server,
    configuration?.user,
    configuration?.password,
    configuration?.ignoreCertificateErrors,
  ]);

  const signInStatus = getSignInStatus(configuration?.user, configuration?.password);
  const dataServer = (
    <StringProperty
      property="Data Server"
      disabled={pending}
      value={configuration?.server}
      onChange={onChangeServer}
      suffix={(
        <DiagnoseState
          diagnosed={webdavDiagnosticsDiagnosed}
          error={webdavDiagnosticsError}
        />
      )}
    >
      <Button
        disabled={!configuration?.server || !configuration?.password || diagnosing}
        onClick={testWebdav}
      >
        TEST
      </Button>
    </StringProperty>
  );
  const apiServer = (
    <StringProperty
      property="API Server"
      disabled={pending}
      value={configuration?.api}
      onChange={onChangeAPI}
      suffix={(
        <DiagnoseState
          diagnosed={apiDiagnosticsDiagnosed}
          error={apiDiagnosticsError}
        />
      )}
    >
      <Button
        disabled={!configuration?.api || !configuration?.password || diagnosing}
        onClick={testApi}
      >
        TEST
      </Button>
    </StringProperty>
  );

  return (
    <ConfigProvider componentSize="small">
      <div
        className={
          classNames(
            className,
            'configuration',
          )
        }
        style={style}
      >
        <div className="configuration-body">
          <Tabs
            className="authentication-tabs"
            activeKey={configuration?.authMode || AUTH_MODES.automatic}
            onChange={onChangeAuthMode}
            items={[
              {
                key: AUTH_MODES.automatic,
                label: 'Automatic',
                children: (
                  <>
                    <div className="configuration-row">
                      <div
                        className={
                          classNames(
                            'property-value-container',
                            'sign-in-status',
                            { expired: !signingIn && signInStatus.expired },
                          )
                        }
                      >
                        {signingIn ? 'Waiting for the sign-in in the browser...' : signInStatus.text}
                      </div>
                      {
                        signingIn ? (
                          <Button onClick={onCancelSignIn}>
                            Cancel
                          </Button>
                        ) : (
                          <Button
                            type={signInStatus.signedIn ? 'default' : 'primary'}
                            disabled={pending || diagnosing}
                            onClick={onSignIn}
                          >
                            {signInStatus.signedIn ? 'Sign in again' : 'Sign in'}
                          </Button>
                        )
                      }
                    </div>
                    <div className="sign-in-info">
                      <div>
                        API Server:
                        <span className="sign-in-info-value">
                          {
                            configuration?.api?.trim() && !signingIn && !pending ? (
                              <Typography.Link onClick={onEditApi}>
                                {configuration.api}
                              </Typography.Link>
                            ) : (configuration?.api || 'not specified')
                          }
                        </span>
                      </div>
                      <div>
                        Data Server:
                        <span className="sign-in-info-value">
                          {configuration?.server || 'not specified'}
                        </span>
                      </div>
                    </div>
                  </>
                ),
              },
              {
                key: AUTH_MODES.manual,
                label: 'Manual',
                disabled: signingIn,
                children: (
                  <>
                    {dataServer}
                    {apiServer}
                    <StringProperty
                      property="User name"
                      disabled={pending}
                      value={configuration?.user}
                      onChange={onChangeUser}
                    />
                    <StringProperty
                      property="Password"
                      disabled={pending}
                      secure
                      value={configuration?.password}
                      onChange={onChangePassword}
                    />
                  </>
                ),
              },
            ]}
          />
          <Modal
            open={apiDialogOpen}
            title="API Server"
            okText={apiDialogSignsIn ? 'Sign in' : 'Save'}
            okButtonProps={{ disabled: !(apiDraft || '').trim() }}
            onOk={onConfirmApi}
            onCancel={() => setApiDraft(undefined)}
            destroyOnClose
          >
            <p>
              {'Specify the address of the API server, e.g. https://<server-name>/pipeline/restapi/'}
            </p>
            <Input
              ref={apiInput}
              value={apiDraft}
              onChange={(event) => setApiDraft(event.target.value)}
              onPressEnter={onConfirmApi}
            />
          </Modal>
          <FTPServers
            configuration={configuration}
            onChangeProperty={onChangeProperty}
          />
          <BooleanProperty
            value={configuration?.ignoreCertificateErrors}
            onChange={onChangeIgnoreCertificateErrors}
            property="Ignore certificate errors"
          />
          <BooleanProperty
            value={configuration?.updatePermissions}
            onChange={onChangeUpdatePermissions}
            property="Update destination file permissions after copy / create operation"
          />
          <BooleanProperty
            value={configuration?.logsEnabled}
            onChange={onChangeLogsEnabled}
            property="Enable logging"
          />
          {
            (webdavDiagnosticsLogs || apiDiagnosticsLogs) && (
              <>
                <Divider />
                <StringProperty
                  property="WebDAV Network log file"
                  value={webdavDiagnosticsLogs}
                  propertyStyle={DIAGNOSE_PROPERTY_STYLE}
                />
                <StringProperty
                  property="API Network log file"
                  value={apiDiagnosticsLogs}
                  propertyStyle={DIAGNOSE_PROPERTY_STYLE}
                />
              </>
            )
          }
          {
            (configuration?.version || configuration?.componentVersion) && (
              <>
                <Divider />
                {
                  configuration?.version && (
                    <div className="version-row">
                      App Version:
                      <span className="version">{configuration?.version}</span>
                    </div>
                  )
                }
                {
                  configuration?.componentVersion && (
                    <div className="version-row">
                      App Component Version:
                      <span className="version">{configuration?.componentVersion}</span>
                    </div>
                  )
                }
              </>
            )
          }
          <AutoUpdateButton />
        </div>
        <div
          className="configuration-footer"
        >
          <Button
            onClick={onClose}
          >
            Cancel
          </Button>
          <Button
            type="primary"
            disabled={signingIn}
            onClick={onSaveCallback}
          >
            Save
          </Button>
        </div>
      </div>
    </ConfigProvider>
  );
}

Configuration.propTypes = {
  className: PropTypes.string,
  style: PropTypes.object,
};

Configuration.defaultProps = {
  className: undefined,
  style: undefined,
};

function ConfigurationHOC({ className, style }) {
  return (
    <Diagnostics>
      <Configuration className={className} style={style} />
    </Diagnostics>
  );
}

ConfigurationHOC.propTypes = {
  className: PropTypes.string,
  style: PropTypes.object,
};

ConfigurationHOC.defaultProps = {
  className: undefined,
  style: undefined,
};

export default ConfigurationHOC;
