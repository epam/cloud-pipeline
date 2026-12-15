/*
 * Copyright 2017-2026 EPAM Systems, Inc. (https://www.epam.com/)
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

package com.epam.pipeline.entity.pipeline;

import com.epam.pipeline.entity.pipeline.run.parameter.PipelineRunParameter;
import org.junit.jupiter.api.Test;
import org.apache.commons.lang3.StringUtils;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.hamcrest.core.Is.is;
import static org.hamcrest.MatcherAssert.assertThat;

public class PipelineRunTest {

    private static final String PARAM1_NAME = "param1";
    private static final String PARAM1_TYPE = "input";
    private static final String PARAM1_VALUE = "value1";

    private static final String PARAM2_NAME = "param2";
    private static final String PARAM2_TYPE = "output";
    private static final String PARAM2_VALUE = "value";
    private static final String PARAM2_VALUE_WITH_DELIMITER = "value";

    @Test
    public void shouldParseParamWithTypeValueParam() {
        PipelineRun pipelineRun = new PipelineRun();
        pipelineRun.setParams(glueParams(glueParam(PARAM1_NAME, PARAM1_VALUE, PARAM1_TYPE),
                glueParam(PARAM2_NAME, PARAM2_VALUE_WITH_DELIMITER, PARAM2_TYPE)));
        pipelineRun.parseParameters();
        List<PipelineRunParameter> pipelineRunParameters = pipelineRun.getPipelineRunParameters();
        assertThat(pipelineRunParameters.size(), is(2));

        assertThat(pipelineRunParameters.get(0).getName(), is(PARAM1_NAME));
        assertThat(pipelineRunParameters.get(0).getValue(), is(PARAM1_VALUE));
        assertThat(pipelineRunParameters.get(0).getType(), is(PARAM1_TYPE));

        assertThat(pipelineRunParameters.get(1).getName(), is(PARAM2_NAME));
        assertThat(pipelineRunParameters.get(1).getValue(), is(PARAM2_VALUE_WITH_DELIMITER));
        assertThat(pipelineRunParameters.get(1).getType(), is(PARAM2_TYPE));
    }

    @Test
    public void shouldParseSingleValueParam() {
        PipelineRun pipelineRun = new PipelineRun();
        pipelineRun.setParams(glueParam(PARAM1_NAME, PARAM1_VALUE));
        pipelineRun.parseParameters();
        List<PipelineRunParameter> pipelineRunParameters = pipelineRun.getPipelineRunParameters();
        assertThat(pipelineRunParameters.size(), is(1));
        assertThat(pipelineRunParameters.get(0).getName(), is(PARAM1_NAME));
        assertThat(pipelineRunParameters.get(0).getValue(), is(PARAM1_VALUE));
    }

    @Test
    public void shouldParseSeveralParams() {
        PipelineRun pipelineRun = new PipelineRun();
        pipelineRun.setParams(glueParams(glueParam(PARAM1_NAME, PARAM1_VALUE), glueParam(PARAM2_NAME, PARAM2_VALUE)));
        pipelineRun.parseParameters();
        List<PipelineRunParameter> pipelineRunParameters = pipelineRun.getPipelineRunParameters();
        assertThat(pipelineRunParameters.size(), is(2));
        assertThat(pipelineRunParameters.get(0).getName(), is(PARAM1_NAME));
        assertThat(pipelineRunParameters.get(0).getValue(), is(PARAM1_VALUE));
        assertThat(pipelineRunParameters.get(1).getName(), is(PARAM2_NAME));
        assertThat(pipelineRunParameters.get(1).getValue(), is(PARAM2_VALUE));
    }

    @Test
    public void shouldParseMultiValueParam() {
        PipelineRun pipelineRun = new PipelineRun();
        String multiValue = Stream.of(PARAM1_VALUE, PARAM2_VALUE).collect(Collectors.joining(","));
        pipelineRun.setParams(glueParam(PARAM1_NAME, multiValue));
        pipelineRun.parseParameters();
        List<PipelineRunParameter> pipelineRunParameters = pipelineRun.getPipelineRunParameters();
        assertThat(pipelineRunParameters.size(), is(1));
        assertThat(pipelineRunParameters.get(0).getName(), is(PARAM1_NAME));
        assertThat(pipelineRunParameters.get(0).getValue(), is(multiValue));
    }

    @Test
    public void shouldReadTheRequiredPoolIdFromTheCpCapPoolIdParameter() {
        assertThat(runWithPoolId("5").getRequiredPoolId(), is(Optional.of(5L)));
    }

    @Test
    public void shouldHaveNoRequiredPoolIdForAnOrdinaryRun() {
        final PipelineRun run = new PipelineRun();
        run.setPipelineRunParameters(Collections.emptyList());

        assertThat(run.getRequiredPoolId(), is(Optional.empty()));
        assertThat(runWithPoolId(" ").getRequiredPoolId(), is(Optional.empty()));
    }

    @Test
    public void shouldHaveNoRequiredPoolIdForAMalformedValueRatherThanThrowing() {
        assertThat(runWithPoolId("not-a-number").getRequiredPoolId(), is(Optional.empty()));
    }

    private PipelineRun runWithPoolId(final String value) {
        final PipelineRun run = new PipelineRun();
        run.setPipelineRunParameters(Collections.singletonList(
                new PipelineRunParameter(PipelineRun.CP_CAP_POOL_ID, value)));
        return run;
    }

    private String glueParams(String... param) {
        return Arrays.stream(param).collect(Collectors.joining(PipelineRun.PARAM_DELIMITER));
    }

    private String glueParam(String name, String value) {
        return glueParam(name, value, null);
    }

    private String glueParam(String name, String value, String type) {
        String result = name + PipelineRun.KEY_VALUE_DELIMITER + value;
        if (StringUtils.isNotBlank(type)) {
            result += PipelineRun.KEY_VALUE_DELIMITER + type;
        }
        return result;
    }
}