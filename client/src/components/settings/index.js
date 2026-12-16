/*
 * Copyright 2017-2020 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

import React from 'react';
import {observable, computed} from 'mobx';
import {inject, observer} from 'mobx-react';
import {Row, Menu} from 'antd';
import classNames from 'classnames';
import PipelineGitCredentials from '../../models/pipelines/PipelineGitCredentials';
import AdaptedLink from '../special/AdaptedLink';
import styles from './styles.css';
import Roles from '../../models/user/Roles';
import roleModel from '../../utils/roleModel';
import {canViewAdminSettings} from './utilities/settings-access';
import 'highlight.js/styles/github.css';

export const SettingsTabs = [
  {
    key: 'cli',
    path: '/settings/cli',
    title: 'CLI',
    available: () => true
  },
  {
    key: 'events',
    path: '/settings/events',
    title: 'System events',
    available: (user) => canViewAdminSettings(user)
  },
  {
    key: 'user',
    path: '/settings/user',
    title: 'User management',
    available: (user, props, users, roles) => {
      if (!user) {
        return false;
      }
      if (roleModel.userIs.usersReader(user)) {
        return true;
      }
      const usersHasSharedPermissions = users
        .some(user => roleModel.readAllowed(user));
      const groupsHasSharedPermissions = roles
        .some(r => roleModel.readAllowed(r));
      return usersHasSharedPermissions || groupsHasSharedPermissions;
    }
  },
  {
    key: 'email',
    path: '/settings/email',
    title: 'Email notifications',
    available: (user) => canViewAdminSettings(user)
  },
  {
    key: 'preferences',
    path: '/settings/preferences',
    title: 'Preferences',
    available: (user) => canViewAdminSettings(user)
  },
  {
    key: 'regions',
    path: '/settings/regions',
    title: 'Cloud regions',
    available: (user) => canViewAdminSettings(user)
  },
  {
    key: 'dictionaries',
    path: '/settings/dictionaries',
    title: 'System Dictionaries',
    available: (user) => canViewAdminSettings(user)
  },
  {
    key: 'system',
    path: '/settings/system',
    title: 'System Management',
    available: (user) => canViewAdminSettings(user)
  },
  {
    key: 'profile',
    path: '/settings/profile',
    title: 'My Profile',
    available: () => true
  }
];

@inject(() => ({
  pipelineGitCredentials: new PipelineGitCredentials()
}))
@inject('users')
@roleModel.authenticationInfo
@observer
export default class extends React.Component {
  @observable
  _roles = new Roles();

  componentDidMount () {
    this._roles.fetch();
  }

  componentDidUpdate (prevProps) {
    const {location} = this.props;
    if (location) {
      const {pathname} = location;
      const {pathname: prevPathname} = prevProps.location;
      if (prevPathname !== pathname) {
        this._roles.fetch();
      }
    }
  }

  @computed
  get users () {
    return this.props.users?.loaded
      ? (this.props.users.value || [])
      : [];
  }

  @computed
  get roles () {
    return this._roles.loaded
      ? (this._roles.value || [])
      : [];
  }

  get currentUser () {
    const {authenticatedUserInfo} = this.props;
    return authenticatedUserInfo.loaded
      ? authenticatedUserInfo.value
      : undefined;
  };

  renderSettingsNavigation = () => {
    const {router: {location}} = this.props;
    const tabs = SettingsTabs.filter(tab => tab.available(
      this.currentUser,
      this.props,
      this.users,
      this.roles
    ));
    const activeTab = location.pathname.split('/').filter(Boolean)[1];
    return (
      <Row
        gutter={16}
        type="flex"
        justify="center"
        className={styles.rowMenu}
      >
        <Menu
          mode="horizontal"
          selectedKeys={[activeTab]}
          className={styles.tabsMenu}
        >
          {
            tabs.map(tab => (
              <Menu.Item key={tab.key}>
                <AdaptedLink
                  to={tab.path}
                  location={location}>
                  {tab.title}
                </AdaptedLink>
              </Menu.Item>
            ))
          }
        </Menu>
      </Row>
    );
  };

  render () {
    const {children} = this.props;
    return (
      <div
        className={
          classNames(
            styles.container,
            'cp-panel',
            'cp-panel-no-hover',
            'cp-panel-borderless'
          )
        }
      >
        {this.renderSettingsNavigation()}
        {children}
      </div>
    );
  };
}
