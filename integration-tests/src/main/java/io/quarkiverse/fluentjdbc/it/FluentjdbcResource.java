/*
* Licensed to the Apache Software Foundation (ASF) under one or more
* contributor license agreements.  See the NOTICE file distributed with
* this work for additional information regarding copyright ownership.
* The ASF licenses this file to You under the Apache License, Version 2.0
* (the "License"); you may not use this file except in compliance with
* the License.  You may obtain a copy of the License at
*
*      http://www.apache.org/licenses/LICENSE-2.0
*
* Unless required by applicable law or agreed to in writing, software
* distributed under the License is distributed on an "AS IS" BASIS,
* WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
* See the License for the specific language governing permissions and
* limitations under the License.
*/
package io.quarkiverse.fluentjdbc.it;

import java.lang.reflect.Proxy;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;

import javax.sql.DataSource;

import jakarta.enterprise.context.ApplicationScoped;
import jakarta.enterprise.inject.Produces;
import jakarta.inject.Inject;
import jakarta.inject.Singleton;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;

import org.codejargon.fluentjdbc.api.mapper.ObjectMappers;

import io.quarkus.arc.Unremovable;
import io.quarkus.runtime.annotations.RegisterForProxy;

@Path("/fluentjdbc")
@ApplicationScoped
@RegisterForProxy(targets = DataSource.class)
@RegisterForProxy(targets = ResultSet.class)
@RegisterForProxy(targets = ResultSetMetaData.class)
public class FluentjdbcResource {

    @Inject
    ObjectMappers objectMappers;

    @GET
    public String hello() {
        return "Hello fluentjdbc";
    }

    @GET
    @Path("/record")
    public String record() throws SQLException {
        var metadata = (ResultSetMetaData) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[] { ResultSetMetaData.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getColumnCount" -> 2;
                    case "getColumnLabel" -> (int) args[0] == 1 ? "fruit_name" : "id";
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        var row = (ResultSet) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { ResultSet.class },
                (proxy, method, args) -> switch (method.getName()) {
                    case "getMetaData" -> metadata;
                    case "getString" -> "apple";
                    case "getInt" -> 12;
                    case "wasNull" -> false;
                    default -> throw new UnsupportedOperationException(method.getName());
                });
        var fruit = this.objectMappers.forClass(Fruit.class).map(row);
        return fruit.fruitName() + ":" + fruit.id();
    }

    @Produces
    @Singleton
    @Unremovable
    DataSource dataSource() {
        return (DataSource) Proxy.newProxyInstance(getClass().getClassLoader(), new Class<?>[] { DataSource.class },
                (proxy, method, args) -> {
                    throw new UnsupportedOperationException(method.getName());
                });
    }

    public record Fruit(String fruitName, int id) {
    }
}
