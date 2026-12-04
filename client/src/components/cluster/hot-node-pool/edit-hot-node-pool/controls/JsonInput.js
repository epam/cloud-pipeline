/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 *  Unless required by applicable law or agreed to in writing, software
 *  distributed under the License is distributed on an "AS IS" BASIS,
 *  WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 *  See the License for the specific language governing permissions and
 *  limitations under the License.
 */

import React from 'react';
import PropTypes from 'prop-types';
import {Input} from 'antd';
import classNames from 'classnames';
import HintControl from './HintControl';
import styles from '../../edit-hot-node-pool.css';

// A launch configuration the API derives for a shareable pool is 18 lines pretty-printed,
// so the cap is set above that.
const MAX_ROWS = 20;

// `rows` is the minimum; a value is counted by its newlines, so a single pasted line of
// minified JSON still gets the minimum.
function rowsForValue (value, minRows) {
  const lines = String(value || '').split('\n').length;
  return Math.max(minRows, Math.min(lines, MAX_ROWS));
}

// Reports the raw text, never a parsed object: the caller owns both the parsing and the
// error it produces, so an unparseable draft stays on screen instead of being discarded.
function JsonInput ({
  label,
  value,
  onChange,
  disabled,
  rows,
  placeholder,
  hint,
  error,
  touched
}) {
  const onChangeText = (event) => onChange(event.target.value || undefined);
  return (
    <div>
      <div className={classNames(styles.formRow, styles.multiRow)}>
        <span className={styles.label}>
          {label}
        </span>
        <div className={styles.formItem}>
          <Input.TextArea
            disabled={disabled}
            value={value}
            rows={rowsForValue(value, rows)}
            placeholder={placeholder}
            onChange={onChangeText}
          />
        </div>
        <HintControl hint={hint} />
      </div>
      {
        error && touched && (
          <div className={classNames(styles.formRow, styles.error, 'cp-error')}>
            {error}
          </div>
        )
      }
    </div>
  );
}

JsonInput.propTypes = {
  label: PropTypes.node,
  value: PropTypes.string,
  onChange: PropTypes.func,
  disabled: PropTypes.bool,
  rows: PropTypes.number,
  placeholder: PropTypes.string,
  hint: PropTypes.node,
  error: PropTypes.string,
  touched: PropTypes.bool
};

JsonInput.defaultProps = {
  rows: 5
};

export default JsonInput;
