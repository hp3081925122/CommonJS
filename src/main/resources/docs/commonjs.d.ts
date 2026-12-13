// CommonJS 1.21.1 (KubeJS 7) 类型声明文件，供 ProbeJS 与编辑器智能提示使用。

type CommonScriptSide = 'startup' | 'server' | 'client';

interface SyncOptions {
    /** 是否持久化到世界 SavedData（全服）或玩家持久 NBT（按玩家），默认 false */
    persist?: boolean;
    /** persist 为 false 时，/reload 是否保留运行时内存数据，默认 false */
    keepOnReload?: boolean;
}

type SyncUnsubscribe = () => void;

interface SyncedArray<T = any> extends Iterable<T> {
    length: number;
    [index: number]: T;
    readonly $key: string;
    readonly $readOnly: boolean;

    push(...items: T[]): number;
    pop(): T | undefined;
    shift(): T | undefined;
    unshift(...items: T[]): number;
    splice(start: number, deleteCount?: number, ...items: T[]): T[];
    set(index: number, value: T): this;
    clear(): this;
    $clear(): this;
    replaceAll(items: T[]): this;
    $replace(items: T[]): this;

    includes(value: T): boolean;
    indexOf(value: T): number;
    lastIndexOf(value: T): number;
    forEach(callback: (item: T, index: number, array: SyncedArray<T>) => void): void;
    map<R>(callback: (item: T, index: number, array: SyncedArray<T>) => R): R[];
    filter(callback: (item: T, index: number, array: SyncedArray<T>) => boolean): T[];
    find(callback: (item: T, index: number, array: SyncedArray<T>) => boolean): T | undefined;
    some(callback: (item: T, index: number, array: SyncedArray<T>) => boolean): boolean;
    every(callback: (item: T, index: number, array: SyncedArray<T>) => boolean): boolean;
    slice(start?: number, end?: number): T[];
    join(separator?: string): string;
    toArray(): T[];
    $toArray(): T[];
    toJSON(): T[];

    onChange(callback: (snapshot: T[], key: string) => void): SyncUnsubscribe;
    $onChange(callback: (snapshot: T[], key: string) => void): SyncUnsubscribe;
}

type SyncedObject<T extends Record<string, any> = Record<string, any>> = T & {
    readonly $key: string;
    readonly $readOnly: boolean;
    $onChange(callback: (snapshot: T, key: string) => void): SyncUnsubscribe;
    $assign(patch: Partial<T>): SyncedObject<T>;
    $replace(next: T): SyncedObject<T>;
    $clear(): SyncedObject<T>;
    $has(key: string): boolean;
    $keys(): string[];
    $values(): any[];
    $entries(): [string, any][];
    $toObject(): T;
    toJSON(): T;
};

interface SyncedValue<T = any> {
    value: T;
    readonly $key: string;
    readonly $readOnly: boolean;
    get(): T;
    set(value: T): this;
    onChange(callback: (value: T, key: string) => void): SyncUnsubscribe;
    toJSON(): T;
}

interface PlayerSyncHandle<H, S = any> {
    readonly $key: string;
    /** 客户端直接读取当前本地玩家的同步镜像 */
    readonly local: H;
    /** 服务端按玩家实例或 UUID 读写该玩家的同步容器 */
    of(player: any): H;
    onLocalChange(callback: (snapshot: S, key: string) => void): SyncUnsubscribe;
    onChange(callback: (snapshot: S, key: string) => void): SyncUnsubscribe;
}

type CommonConfigView<T extends Record<string, any>> = Readonly<T> & {
    readonly $name: string;
    readonly $path: string;
    $toObject(): T;
    $reload(): CommonConfigView<T>;
    $onChange(callback: (snapshot: T, name: string) => void): SyncUnsubscribe;
    toJSON(): T;
};

interface CommonNetChannelOptions {
    /** 服务端每玩家每秒允许接收的 C2S 消息上限，默认 20；设为 0 关闭限流 */
    rateLimitPerSecond?: number;
}

interface CommonNetChannel<C2S = any, S2C = any> {
    readonly name: string;
    onServer(handler: (player: any, data: C2S, channel: string) => void): SyncUnsubscribe;
    onClient(handler: (data: S2C, channel: string) => void): SyncUnsubscribe;
    sendToServer(data?: C2S): void;
    sendTo(player: any, data?: S2C): void;
    sendToAll(data?: S2C): void;
    sendToDimension(serverLevel: any, data?: S2C): void;
    sendToTracking(entity: any, data?: S2C): void;
}

declare const Common: {
    readonly side: CommonScriptSide;
    readonly isStartup: boolean;
    readonly isServer: boolean;
    readonly isClient: boolean;
    readonly isDedicatedServer: boolean;
    readonly isPhysicalClient: boolean;

    onStartup(action: () => void): void;
    onServer(action: () => void): void;
    onClient(action: () => void): void;
    onDedicatedServer(action: () => void): void;
    onPhysicalClient(action: () => void): void;
    onSide(side: CommonScriptSide | CommonScriptSide[], action: () => void): void;
};

declare const CommonSync: {
    array<T = any>(key: string, initial?: T[], options?: SyncOptions | boolean): SyncedArray<T>;
    list<T = any>(key: string, initial?: T[], options?: SyncOptions | boolean): SyncedArray<T>;
    object<T extends Record<string, any> = Record<string, any>>(key: string, initial?: T, options?: SyncOptions | boolean): SyncedObject<T>;
    map<T extends Record<string, any> = Record<string, any>>(key: string, initial?: T, options?: SyncOptions | boolean): SyncedObject<T>;
    value<T = any>(key: string, initial?: T, options?: SyncOptions | boolean): SyncedValue<T>;

    playerArray<T = any>(key: string, initial?: T[], options?: SyncOptions | boolean): PlayerSyncHandle<SyncedArray<T>, T[]>;
    playerList<T = any>(key: string, initial?: T[], options?: SyncOptions | boolean): PlayerSyncHandle<SyncedArray<T>, T[]>;
    playerObject<T extends Record<string, any> = Record<string, any>>(key: string, initial?: T, options?: SyncOptions | boolean): PlayerSyncHandle<SyncedObject<T>, T>;
    playerMap<T extends Record<string, any> = Record<string, any>>(key: string, initial?: T, options?: SyncOptions | boolean): PlayerSyncHandle<SyncedObject<T>, T>;
    playerValue<T = any>(key: string, initial?: T, options?: SyncOptions | boolean): PlayerSyncHandle<SyncedValue<T>, T>;

    onChange(target: any, callback: (snapshot: any, key: string) => void): SyncUnsubscribe;
    assign<T extends Record<string, any>>(target: SyncedObject<T>, patch: Partial<T>): SyncedObject<T>;
    replace(target: any, next: any): any;
    clear(target: any): any;
};

declare function SyncArray<T = any>(key: string, initial?: T[], options?: SyncOptions | boolean): SyncedArray<T>;
declare function SyncObject<T extends Record<string, any> = Record<string, any>>(key: string, initial?: T, options?: SyncOptions | boolean): SyncedObject<T>;
declare function SyncValue<T = any>(key: string, initial?: T, options?: SyncOptions | boolean): SyncedValue<T>;
declare function SyncPlayerArray<T = any>(key: string, initial?: T[], options?: SyncOptions | boolean): PlayerSyncHandle<SyncedArray<T>, T[]>;
declare function SyncPlayerObject<T extends Record<string, any> = Record<string, any>>(key: string, initial?: T, options?: SyncOptions | boolean): PlayerSyncHandle<SyncedObject<T>, T>;
declare function SyncPlayerValue<T = any>(key: string, initial?: T, options?: SyncOptions | boolean): PlayerSyncHandle<SyncedValue<T>, T>;

declare const CommonConfig: {
    define<T extends Record<string, any>>(name: string, defaults: T): CommonConfigView<T>;
    get<T extends Record<string, any> = Record<string, any>>(name: string): CommonConfigView<T>;
    reloadAll(): void;
};

declare const CommonNet: {
    channel<C2S = any, S2C = any>(name: string, options?: CommonNetChannelOptions | number): CommonNetChannel<C2S, S2C>;
};
