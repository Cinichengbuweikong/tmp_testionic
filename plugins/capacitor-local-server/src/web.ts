import { WebPlugin } from '@capacitor/core';

import type {
  AddRouteOptions,
  AddWsRouteOptions,
  ApiServerInfo,
  ListRoutesResult,
  ListWsRoutesResult,
  LocalServerPlugin,
  RemoveRouteOptions,
  RemoveRouteResult,
  RemoveWsRouteOptions,
  RemoveWsRouteResult,
  RespondToRequestOptions,
  RespondToRequestResult,
  RouteInfo,
  SetRouteEnabledOptions,
  SetWsRouteEnabledOptions,
  StartApiServerOptions,
  StartStaticServerOptions,
  StartWebSocketServerOptions,
  StaticServerInfo,
  WebSocketServerInfo,
  WsCloseConnectionOptions,
  WsCloseConnectionResult,
  WsRouteInfo,
  WsSendOptions,
  WsSendResult,
} from './definitions';

const UNAVAILABLE = 'LocalServer requires a native platform (Android/iOS): browsers cannot listen on a port';

/**
 * Web 降级实现。
 *
 * 浏览器没有"监听 TCP 端口"的能力，所以所有服务相关方法都抛错（错误码 `UNAVAILABLE`）。
 * 纯 JS 的 base64 / 路由工具（`capacitor-local-server` 的其他导出）在 Web 端照常可用。
 */
export class LocalServerWeb extends WebPlugin implements LocalServerPlugin {
  async startStaticServer(_options: StartStaticServerOptions): Promise<StaticServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async stopStaticServer(): Promise<StaticServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async getStaticServerInfo(): Promise<StaticServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async startApiServer(_options?: StartApiServerOptions): Promise<ApiServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async stopApiServer(): Promise<ApiServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async getApiServerInfo(): Promise<ApiServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async listRoutes(): Promise<ListRoutesResult> {
    throw this.unavailable(UNAVAILABLE);
  }

  async setRouteEnabled(_options: SetRouteEnabledOptions): Promise<RouteInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async addRoute(_options: AddRouteOptions): Promise<RouteInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async removeRoute(_options: RemoveRouteOptions): Promise<RemoveRouteResult> {
    throw this.unavailable(UNAVAILABLE);
  }

  async respondToRequest(_options: RespondToRequestOptions): Promise<RespondToRequestResult> {
    throw this.unavailable(UNAVAILABLE);
  }

  async startWebSocketServer(_options?: StartWebSocketServerOptions): Promise<WebSocketServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async stopWebSocketServer(): Promise<WebSocketServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async getWebSocketServerInfo(): Promise<WebSocketServerInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async listWsRoutes(): Promise<ListWsRoutesResult> {
    throw this.unavailable(UNAVAILABLE);
  }

  async setWsRouteEnabled(_options: SetWsRouteEnabledOptions): Promise<WsRouteInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async addWsRoute(_options: AddWsRouteOptions): Promise<WsRouteInfo> {
    throw this.unavailable(UNAVAILABLE);
  }

  async removeWsRoute(_options: RemoveWsRouteOptions): Promise<RemoveWsRouteResult> {
    throw this.unavailable(UNAVAILABLE);
  }

  async wsSend(_options: WsSendOptions): Promise<WsSendResult> {
    throw this.unavailable(UNAVAILABLE);
  }

  async wsCloseConnection(_options: WsCloseConnectionOptions): Promise<WsCloseConnectionResult> {
    throw this.unavailable(UNAVAILABLE);
  }
}
