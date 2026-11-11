package com.stockmarket.business;

import com.stockmarket.business.model.Account;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 账户管理器（AccountManager）—— 业务层组件之一。
 *
 * <p><b>职责：统一管理所有交易账户的注册与查找。</b>
 * 作业文档把它列在业务层，因为“谁在交易、账户在哪儿”属于业务规则，
 * 不是撮合算法的一部分。
 *
 * <p>拆出来之前，账户表是撮合引擎自己拿着的一个 Map；
 * 拆出来之后，引擎只负责“找到账户、校验、划转”，
 * 至于账户存在哪、怎么注册，交给这个类。
 *
 * <p><b>第 11 周的改造（已完成）：</b>
 * 作业要求“挂单冻结资金”，现在 {@link Account} 的现金和持仓都拆成了
 * 「可用 / 冻结」两部分，冻结与解冻由账户自己提供（{@code reserveCash}、
 * {@code releaseCash}、{@code reserveShares}、{@code releaseShares}）。
 * 这个类仍然只负责“账户存在哪、怎么注册”，不碰冻结规则。
 */
public class AccountManager {

    /** 账户标识（智能体名字）-> 账户 */
    private final Map<String, Account> accounts = new LinkedHashMap<>();

    /** 注册一个账户。重复注册同一个 ownerId 会覆盖旧账户，此处故意保留这个语义 */
    public void register(Account account) {
        if (account == null) {
            throw new IllegalArgumentException("账户不能为 null");
        }
        accounts.put(account.getOwnerId(), account);
    }

    /** 按标识查找账户，找不到返回 null（查询语义） */
    public Account find(String ownerId) {
        return accounts.get(ownerId);
    }

    /**
     * 按标识取账户，找不到抛异常（下单语义）。
     *
     * @throws IllegalArgumentException 账户不存在
     */
    public Account require(String ownerId) {
        Account account = accounts.get(ownerId);
        if (account == null) {
            throw new IllegalArgumentException("账户不存在：" + ownerId);
        }
        return account;
    }

    /** 是否已注册该账户 */
    public boolean contains(String ownerId) {
        return accounts.containsKey(ownerId);
    }

    /** 全部账户（只读），用于收盘结算时遍历 */
    public Collection<Account> all() {
        return Collections.unmodifiableCollection(accounts.values());
    }

    /** 账户数量 */
    public int size() {
        return accounts.size();
    }
}
