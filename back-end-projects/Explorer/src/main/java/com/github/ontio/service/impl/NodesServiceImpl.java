/*
 * Copyright (C) 2018 The ontology Authors
 * This file is part of The ontology library.
 *
 * The ontology is free software: you can redistribute it and/or modify
 * it under the terms of the GNU Lesser General Public License as published by
 * the Free Software Foundation, either version 3 of the License, or
 * (at your option) any later version.
 *
 * The ontology is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU Lesser General Public License for more details.
 *
 * You should have received a copy of the GNU Lesser General Public License
 * along with The ontology.  If not, see <http://www.gnu.org/licenses/>.
 */

package com.github.ontio.service.impl;

import com.alibaba.fastjson.JSONObject;
import com.github.ontio.common.Address;
import com.github.ontio.config.ParamsConfig;
import com.github.ontio.core.governance.PeerPoolItem;
import com.github.ontio.exception.ExplorerException;
import com.github.ontio.mapper.*;
import com.github.ontio.model.common.PageResponseBean;
import com.github.ontio.model.common.ResponseBean;
import com.github.ontio.model.dao.*;
import com.github.ontio.model.dto.*;
import com.github.ontio.sdk.exception.SDKException;
import com.github.ontio.service.INodesService;
import com.github.ontio.util.ConstantParam;
import com.github.ontio.util.ErrorInfo;
import com.github.ontio.util.OntologySDKService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.CollectionUtils;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service("NodesService")
public class NodesServiceImpl implements INodesService {

    private static final String CALCULATION_NODE = "CALCULATION_NODE";
    private static final BigDecimal RELEASE_ONG = new BigDecimal(365 * 24 * 60 * 60);

    private final ParamsConfig paramsConfig;

    private final NodeBonusMapper nodeBonusMapper;

    private final NetNodeInfoMapper netNodeInfoMapper;

    private final NodeOverviewMapper nodeOverviewMapper;

    private final NodeRankChangeMapper nodeRankChangeMapper;

    private final NodeRankHistoryMapper nodeRankHistoryMapper;

    private final NodeInfoOnChainMapper nodeInfoOnChainMapper;

    private final NodeInfoOffChainMapper nodeInfoOffChainMapper;

    private final GovernanceMapper governanceMapper;

    private final NodeOverviewHistoryMapper nodeOverviewHistoryMapper;

    private final NodeInspireMapper nodeInspireMapper;

    private final InspireCalculationParamsMapper inspireCalculationParamsMapper;

    private final NodeCycleMapper nodeCycleMapper;

    private final BadNodeMapper badNodeMapper;

    private final BigDecimal eightyPercent = new BigDecimal("0.8");

    @Autowired
    public NodesServiceImpl(ParamsConfig paramsConfig,
                            NodeBonusMapper nodeBonusMapper,
                            NetNodeInfoMapper netNodeInfoMapper,
                            NodeOverviewMapper nodeOverviewMapper,
                            NodeRankChangeMapper nodeRankChangeMapper,
                            NodeInfoOnChainMapper nodeInfoOnChainMapper,
                            NodeRankHistoryMapper nodeRankHistoryMapper,
                            NodeInfoOffChainMapper nodeInfoOffChainMapper,
                            GovernanceMapper governanceMapper,
                            NodeOverviewHistoryMapper nodeOverviewHistoryMapper,
                            NodeInspireMapper nodeInspireMapper,
                            TokenServiceImpl tokenService,
                            InspireCalculationParamsMapper inspireCalculationParamsMapper,
                            NodeCycleMapper nodeCycleMapper,
                            BadNodeMapper badNodeMapper
    ) {
        this.paramsConfig = paramsConfig;
        this.nodeBonusMapper = nodeBonusMapper;
        this.netNodeInfoMapper = netNodeInfoMapper;
        this.nodeOverviewMapper = nodeOverviewMapper;
        this.nodeRankChangeMapper = nodeRankChangeMapper;
        this.nodeInfoOnChainMapper = nodeInfoOnChainMapper;
        this.nodeRankHistoryMapper = nodeRankHistoryMapper;
        this.nodeInfoOffChainMapper = nodeInfoOffChainMapper;
        this.governanceMapper = governanceMapper;
        this.nodeOverviewHistoryMapper = nodeOverviewHistoryMapper;
        this.nodeInspireMapper = nodeInspireMapper;
        this.inspireCalculationParamsMapper = inspireCalculationParamsMapper;
        this.nodeCycleMapper = nodeCycleMapper;
        this.badNodeMapper = badNodeMapper;
    }

    private OntologySDKService sdk;

    private synchronized void initSDK() {
        if (sdk == null) {
            sdk = OntologySDKService.getInstance(paramsConfig);
        }
    }

    public NodeOverview getNodeOverviewInfo() {
        try {
            return nodeOverviewMapper.selectByPrimaryKey(1);
        } catch (Exception e) {
            log.warn("Getting block count to next round failed: {}", e.getMessage());
            return null;
        }
    }

    private Map<String, NodeRankChange> getNodeRankChange() {
        List<NodeRankChange> nodeRankChangeList = nodeRankChangeMapper.selectAll();
        Map<String, NodeRankChange> nodeRankChangeMap = new HashMap<>();
        for (NodeRankChange node : nodeRankChangeList) {
            nodeRankChangeMap.put(node.getPublicKey(), node);
        }
        return nodeRankChangeMap;
    }

    @Override
    public List<NodeInfoOnChainWithRankChange> getCurrentOnChainStakeInfo(String publicKey) {
        try {
            List<NodeInfoOnChainDto> nodeInfoOnChainList = nodeInfoOnChainMapper.selectAllInfo(publicKey);
            Map<String, NodeRankChange> nodeRankChangeMap = getNodeRankChange();
            List<NodeInfoOnChainWithRankChange> nodeInfoOnChainWithRankChanges = new ArrayList<>();
            for (NodeInfoOnChainDto nodeInfo : nodeInfoOnChainList) {
                Long maxAuthorize = nodeInfo.getMaxAuthorize();
                Long initPos = nodeInfo.getInitPos();
                long tenTimesInitPos = initPos * 10;
                if (maxAuthorize > tenTimesInitPos) {
                    nodeInfo.setMaxAuthorize(tenTimesInitPos);
                }
                NodeRankChange nodeRankChange = nodeRankChangeMap.getOrDefault(nodeInfo.getPublicKey(), null);
                if (nodeRankChange == null) {
                    nodeInfoOnChainWithRankChanges.add(new NodeInfoOnChainWithRankChange(nodeInfo, 0));
                } else {
                    nodeInfoOnChainWithRankChanges.add(new NodeInfoOnChainWithRankChange(nodeInfo, nodeRankChange));
                }
            }
            return nodeInfoOnChainWithRankChanges;
        } catch (Exception e) {
            log.warn("Select node infos in chain failed: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public NodeInfoOnChainDto getSingleNodeInfo(String publicKey) {
        initSDK();
        int currentRound = sdk.getGovernanceView();
        NodeInfoOnChainDto nodeInfo = nodeInfoOnChainMapper.selectNodeInfoByPublicKey(publicKey, currentRound - 1, currentRound);
        if (nodeInfo == null) {
            throw new ExplorerException(ErrorInfo.NOT_FOUND);
        }
        String tPeerCost = "";
        String t1PeerCost = "";
        String tStakeCost = "";
        String t1StakeCost = "";
        try {
            String attributesStr = sdk.getAttributes(publicKey);
            if (StringUtils.hasLength(attributesStr)) {
                JSONObject attributes = JSONObject.parseObject(attributesStr);
                tPeerCost = (100 - attributes.getLong("tPeerCost")) + "%";
                t1PeerCost = (100 - attributes.getLong("t1PeerCost")) + "%";
                tStakeCost = (100 - attributes.getLong("tStakeCost")) + "%";
                t1StakeCost = (100 - attributes.getLong("t1StakeCost")) + "%";
            }
        } catch (Exception e) {
            log.error("getSingleNodeInfo sdk.getAttributes error:{}", e.getMessage());
        }
        nodeInfo.setFeeSharingRatioNodeT(tPeerCost);
        nodeInfo.setFeeSharingRatioNodeT1(t1PeerCost);
        nodeInfo.setFeeSharingRatioUserT(tStakeCost);
        nodeInfo.setFeeSharingRatioUserT1(t1StakeCost);
        Long maxAuthorize = nodeInfo.getMaxAuthorize();
        Long initPos = nodeInfo.getInitPos();
        long tenTimesInitPos = initPos * 10;
        if (maxAuthorize > tenTimesInitPos) {
            nodeInfo.setMaxAuthorize(tenTimesInitPos);
        }
        return nodeInfo;
    }

    public long getCurrentTotalStake() {
        try {
            return nodeInfoOnChainMapper.selectTotalStake();
        } catch (Exception e) {
            log.warn("Selecting current total stake failed: {}", e.getMessage());
            return -1;
        }
    }

    @Override
    public NodeInfoOnChain getCurrentOnChainInfo(String publicKey) {
        try {
            return nodeInfoOnChainMapper.selectByPublicKey(publicKey);
        } catch (Exception e) {
            log.warn("Select node off chain info by public key {} failed: {}", publicKey, e.getMessage());
            return new NodeInfoOnChain();
        }
    }

    @Override
    public List<NodeInfoOffChain> getCurrentOffChainInfo() {
        try {
            NodeInfoOffChainDto nodeInfoOffChainDto = NodeInfoOffChainDto.builder()
                    .build();
            List<NodeInfoOffChain> list = nodeInfoOffChainMapper.select(nodeInfoOffChainDto);
            list.forEach(one -> {
                if (!one.getOpenFlag()) {
                    one.setContactMail("");
                    one.setFacebook("");
                    one.setIntroduction("");
                    one.setIp("");
                    one.setLatitude(BigDecimal.ZERO);
                    one.setLongitude(BigDecimal.ZERO);
                    one.setLogoUrl("");
                    one.setRegion("");
                    one.setSocialMedia("");
                    one.setTelegram("");
                    one.setTwitter("");
                    one.setWebsite("");
                    one.setOpenMail("");
                }
            });
            return list;
        } catch (Exception e) {
            log.error("Select node infos off chain failed: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public List<NodeInfoOffChain> getCurrentCandidateOffChainInfo() {
        try {
            return nodeInfoOffChainMapper.selectAllCandidateNodeInfo();
        } catch (Exception e) {
            log.error("Select candidate node infos off chain failed: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public List<NodeInfoOffChain> getCurrentConsensusOffChainInfo() {
        try {
            return nodeInfoOffChainMapper.selectAllConsensusNodeInfo();
        } catch (Exception e) {
            log.error("Select consensus node infos off chain failed: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public NodeInfoOffChain getCurrentOffChainInfo(String publicKey, Integer openFlag) {
        try {
            NodeInfoOffChainDto one = nodeInfoOffChainMapper.selectByPublicKey(publicKey, openFlag);
            if (!one.getOpenFlag()) {
                one.setContactMail("");
                one.setFacebook("");
                one.setIntroduction("");
                one.setIp("");
                one.setLatitude(BigDecimal.ZERO);
                one.setLongitude(BigDecimal.ZERO);
                one.setLogoUrl("");
                one.setRegion("");
                one.setSocialMedia("");
                one.setTelegram("");
                one.setTwitter("");
                one.setWebsite("");
                one.setOpenMail("");
            }
            return one;
        } catch (Exception e) {
            log.warn("Select node off chain info by public key {} failed: {}", publicKey, e.getMessage());
            return new NodeInfoOffChain();
        }
    }

    @Override
    public NodeInfoOffChain getCurrentOffChainInfoPublic(String publicKey, Integer openFlag, String channel) {
        try {
            NodeInfoOffChainDto nodeInfoOffChainDto = nodeInfoOffChainMapper.selectByPublicKey(publicKey, openFlag);
            if (nodeInfoOffChainDto != null && ConstantParam.CHANNEL_ONTO.equalsIgnoreCase(channel)) {
                int nodeStatus = 3;
                initSDK();
                String peerPoolInfoStr = sdk.getPeerPoolInfo(publicKey);
                if (StringUtils.hasLength(peerPoolInfoStr)) {
                    JSONObject peerPoolInfo = JSONObject.parseObject(peerPoolInfoStr);
                    int status = peerPoolInfo.getIntValue("status");
                    if (status == 1 || status == 2) {
                        nodeStatus = 1;
                    } else if (status == 3 || status == 4) {
                        nodeStatus = 2;
                    }
                }
                nodeInfoOffChainDto.setStatus(nodeStatus);
            }
            return nodeInfoOffChainDto;
        } catch (Exception e) {
            log.warn("Select node off chain info by public key {} failed: {}", publicKey, e.getMessage());
            return new NodeInfoOffChain();
        }
    }

    @Override
    public List<NodeBonus> getNodeBonusHistories() {
        try {
            int nodeCount = nodeBonusMapper.selectNodeCount();
            return nodeBonusMapper.selectLatestNodeBonusList(nodeCount);
        } catch (Exception e) {
            log.warn("Select node bonus histories failed: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public NodeBonus getLatestBonusByPublicKey(String publicKey) {
        try {
            return nodeBonusMapper.selectLatestNodeBonusByPublicKey(publicKey);
        } catch (Exception e) {
            log.warn("Select latest node bonus by public key {} failed: {}", publicKey, e.getMessage());
            return new NodeBonus();
        }
    }

    @Override
    public NodeBonus getLatestBonusByAddress(String address) {
        try {
            return nodeBonusMapper.selectLatestNodeBonusByAddress(address);
        } catch (Exception e) {
            log.warn("Select latest node bonus by address {} failed: {}", address, e.getMessage());
            return new NodeBonus();
        }
    }

    @Override
    public List<NodeInfoOnChainWithBonus> getLatestBonusesWithInfos() {
        List<NodeInfoOnChainDto> nodeInfoOnChainLst;
        List<NodeBonus> nodeBonusLst;
        try {
            nodeInfoOnChainLst = nodeInfoOnChainMapper.selectAllInfo(null);
            int nodeCount = nodeBonusMapper.selectNodeCount();
            nodeBonusLst = nodeBonusMapper.selectLatestNodeBonusList(nodeCount);
        } catch (Exception e) {
            log.error("Get latest bonuses with infos: {}", e.getMessage());
            return new ArrayList<>();
        }
        return generateNodeInfoOnChainWithBonusList(nodeInfoOnChainLst, nodeBonusLst);
    }

    @Override
    public List<NodeInfoOnChainWithBonus> searchNodeOnChainWithBonusByName(String name) {
        List<NodeInfoOnChainDto> nodeInfoOnChainLst;
        try {
            nodeInfoOnChainLst = nodeInfoOnChainMapper.searchByName(name);
        } catch (Exception e) {
            log.warn("Search node info on chain with name {} failed: {}", name, e.getMessage());
            return new ArrayList<>();
        }
        List<NodeBonus> nodeBonusLst;
        try {
            nodeBonusLst = nodeBonusMapper.searchLatestNodeBonusListByName(name);
        } catch (Exception e) {
            log.warn("Search node bonus with name {} failed: {}", name, e.getMessage());
            return new ArrayList<>();
        }
        return generateNodeInfoOnChainWithBonusList(nodeInfoOnChainLst, nodeBonusLst);
    }

    private List<NodeInfoOnChainWithBonus> generateNodeInfoOnChainWithBonusList(List<NodeInfoOnChainDto> nodeInfoOnChainLst,
                                                                                List<NodeBonus> nodeBonusLst) {
        List<NodeInfoOnChainWithBonus> nodeInfoOnChainWithBonuses = new ArrayList<>();
        for (NodeInfoOnChainDto nodeInfoOnChain : nodeInfoOnChainLst) {
            String publicKey = nodeInfoOnChain.getPublicKey();
            boolean isMatch = false;
            for (int i = 0; i < nodeBonusLst.size(); i++) {
                NodeBonus nodeBonus = nodeBonusLst.get(i);
                if (nodeBonus.getPublicKey().equals(publicKey)) {
                    isMatch = true;
                    nodeInfoOnChainWithBonuses.add(new NodeInfoOnChainWithBonus(nodeInfoOnChain, nodeBonus));
                    nodeBonusLst.remove(i);
                    break;
                }
            }
            if (!isMatch) {
                nodeInfoOnChainWithBonuses.add(new NodeInfoOnChainWithBonus(nodeInfoOnChain));
            }
        }
        return nodeInfoOnChainWithBonuses;
    }

    @Override
    public List<NetNodeInfo> getActiveNetNodes() {
        try {
            return netNodeInfoMapper.selectAllActiveNodes();
        } catch (Exception e) {
            log.warn("Selecting all active nodes failed {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public List<NetNodeInfo> getAllNodes() {
        try {
            return netNodeInfoMapper.selectAllNodes();
        } catch (Exception e) {
            log.warn("Selecting all nodes failed: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public long getSyncNodeCount() {
        try {
            return netNodeInfoMapper.selectSyncNodeCount();
        } catch (Exception e) {
            log.warn("Selecting sync node count failed: {}", e.getMessage());
            return -1;
        }
    }

    @Override
    public long getCandidateNodeCount() {
        try {
            return nodeInfoOnChainMapper.selectCandidateNodeCount();
        } catch (Exception e) {
            log.warn("Selecting candidate node count failed: {}", e.getMessage());
            return -1;
        }
    }

    @Override
    public long getSyncNodesCount() {
        try {
            return nodeInfoOnChainMapper.selectSyncNodesCount();
        } catch (Exception e) {
            log.warn("Selecting consensus node count failed: {}", e.getMessage());
            return -1;
        }
    }

    @Override
    public long getConsensusNodeCount() {
        try {
            return nodeInfoOnChainMapper.selectConsensusNodeCount();
        } catch (Exception e) {
            log.warn("Selecting consensus node count failed: {}", e.getMessage());
            return -1;
        }
    }

    @Override
    public List<NodeRankChange> getNodeRankChange(boolean isDesc) {
        try {
            if (isDesc) {
                return nodeRankChangeMapper.selectAllChangeInfoInDesc();
            }
            return nodeRankChangeMapper.selectAllChangeInfoInAsc();
        } catch (Exception e) {
            log.warn("Selecting node rank change info failed: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public List<NodeRankHistory> getRecentNodeRankHistory() {
        try {
            long currentRoundBlockHeight = nodeRankHistoryMapper.selectCurrentRoundBlockHeight();
            long firstRoundBlockHeight = currentRoundBlockHeight - 3 * paramsConfig.newStakingRoundBlockCount;
            return nodeRankHistoryMapper.selectRecentNodeRankHistory(firstRoundBlockHeight);
        } catch (Exception e) {
            log.warn("Selecting node rank change info failed: {}", e.getMessage());
            return new ArrayList<>();
        }
    }

    @Override
    public PageResponseBean getGovernanceInfo(String pubKey, Integer pageNum, Integer pageSize) {
        int start = Math.max(pageSize * (pageNum - 1), 0);
        List<GovernanceInfoDto> result = governanceMapper.findGovernanceInfo(pubKey, start, pageSize);
        int count = governanceMapper.countGovernanceInfo(pubKey);
        return new PageResponseBean(result, count);
    }

    @Override
    public JSONObject getRndHistory(int pageSize, int pageNumber) {
        int start = pageSize * (pageNumber - 1) < 0 ? 0 : pageSize * (pageNumber - 1);
        List<NodeOverviewHistory> list = nodeOverviewHistoryMapper.selectNodeRndHistory(start, pageSize);
        int count = nodeOverviewHistoryMapper.selectNodeRndHistoryCount();
        JSONObject result = new JSONObject();
        result.put("rnd_history_list", list);
        result.put("count", count);
        return result;
    }

    @Override
    public PageResponseBean getNodesInspire(Integer pageNum, Integer pageSize) {
        int start = Math.max(pageSize * (pageNum - 1), 0);
        List<NodeInspire> result = nodeInspireMapper.selectNodesInspire(start, pageSize);
        int count = nodeInspireMapper.selectNodesInspireCount();
        return new PageResponseBean(result, count);
    }

    @Override
    public NodeInspire getNodesInspireByPublicKey(String publicKey) {
        NodeInspire nodeInspire = nodeInspireMapper.selectByPrimaryKey(publicKey);
        if (nodeInspire == null) {
            throw new ExplorerException(ErrorInfo.NOT_FOUND);
        }
        return nodeInspire;
    }

    @Override
    public CalculationInspireInfoDto getCalculationNodeIncentivesInfo() {
        initSDK();
        int preConsensusCount = sdk.getPreConsensusCount();
        NodeInfoOnChain theLastConsensusNode = nodeInfoOnChainMapper.selectTheLastConsensusNodeInfo(preConsensusCount);
        NodeInfoOnChain the49thNode = nodeInfoOnChainMapper.selectThe49thNodeInfo();
        CalculationInspireInfoDto resp = new CalculationInspireInfoDto();
        resp.setTheLastConsensusRank(theLastConsensusNode.getNodeRank());
        resp.setTheLastConsensusStake(theLastConsensusNode.getCurrentStake());
        resp.setThe_49thNodeStake(the49thNode.getCurrentStake());
        return resp;
    }

    @Override
    public InspireResultDto calculationNodeIncentives(NodeInspireCalculationDto dto) {
        initSDK();
        BigDecimal oneHundred = new BigDecimal(100);
        int preConsensusCount = sdk.getPreConsensusCount();
        Long initPos = dto.getInitPos();
        Integer nodeType;
        String nodeProportionStr = dto.getNodeProportion();
        String proportion = nodeProportionStr.replace("%", "");
        BigDecimal nodeProportion = new BigDecimal(proportion).divide(oneHundred, 2, RoundingMode.HALF_UP);
        if (initPos < 0 || BigDecimal.ZERO.compareTo(nodeProportion) > 0 || new BigDecimal(1).compareTo(nodeProportion) < 0) {
            throw new ExplorerException(ErrorInfo.PARAM_ERROR);
        }
        List<NodeInfoOnChain> nodeInfoOnChains = nodeInfoOnChainMapper.selectAll();
        if (CollectionUtils.isEmpty(nodeInfoOnChains)) {
            return null;
        }

        NodeInfoOnChain theLastConsensusNode = nodeInfoOnChainMapper.selectTheLastConsensusNodeInfo(preConsensusCount);
        Long theLastConsensusNodeStake = theLastConsensusNode.getCurrentStake();
        NodeInfoOnChain newNode = new NodeInfoOnChain();
        newNode.setPublicKey(CALCULATION_NODE);
        newNode.setInitPos(initPos);
        newNode.setTotalPos(0L);
        if (initPos > theLastConsensusNodeStake) {
            nodeType = 2;
        } else {
            nodeType = 1;
        }
        newNode.setStatus(nodeType);
        newNode.setCurrentStake(initPos);
        nodeInfoOnChains.add(newNode);
        nodeInfoOnChains.sort((v1, v2) -> Long.compare(v2.getInitPos() + v2.getTotalPos(), v1.getInitPos() + v1.getTotalPos()));

        List<NodeInfoOnChain> consensusNodes = new ArrayList<>();
        List<NodeInfoOnChain> candidateNodes = new ArrayList<>();
        Long top49Stake = 0L;
        int nodeIndex = 0;
        // filter consensus and candidate node
        for (int i = 0; i < nodeInfoOnChains.size(); i++) {
            NodeInfoOnChain nodeInfoOnChain = nodeInfoOnChains.get(i);
            if (i < preConsensusCount) {
                consensusNodes.add(nodeInfoOnChain);
            } else {
                candidateNodes.add(nodeInfoOnChain);
            }
            if (i < 49) {
                Long currentStake = nodeInfoOnChain.getCurrentStake();
                top49Stake += currentStake;
            }
            if (CALCULATION_NODE.equals(nodeInfoOnChain.getPublicKey())) {
                nodeIndex = i;
            }
        }

        // Top 49 节点的质押总和
        BigDecimal topStake = new BigDecimal(top49Stake);

        // 第一轮
        BigDecimal first = new BigDecimal(10000000).divide(topStake, 12, RoundingMode.HALF_UP);
        // 第二轮 数据库获取
        List<InspireCalculationParams> inspireCalculationParams = inspireCalculationParamsMapper.selectAll();
        if (CollectionUtils.isEmpty(inspireCalculationParams)) {
            return null;
        }
        InspireCalculationParams params = inspireCalculationParams.get(0);
        BigDecimal totalFpFu = params.getTotalFpFu();
        BigDecimal totalSr = params.getTotalSr();
        BigDecimal ont = params.getOntPrice();
        BigDecimal ong = params.getOngPrice();
        BigDecimal subtract = topStake.subtract(totalFpFu);
        BigDecimal second = totalSr.divide(subtract, 12, RoundingMode.HALF_UP);

        //  候选节点的质押总和
        BigDecimal candidateTotalStake = getTotalStake(candidateNodes);

        BigDecimal consensusTotalStake = getTotalStake(consensusNodes);
        BigDecimal consensusCount = new BigDecimal(consensusNodes.size());
        //  共识节点的平均质押量
        BigDecimal consensusAverageStake = consensusTotalStake.divide(consensusCount, 12, RoundingMode.HALF_UP);

        // A 为所有共识节点的激励系数总和
        Map<String, BigDecimal> consensusInspireMap = new HashMap<>();
        BigDecimal totalConsensusInspire = BigDecimal.ZERO;
        if (nodeType.equals(2)) {
            totalConsensusInspire = getConsensusInspire(consensusAverageStake, consensusInspireMap, consensusNodes);
        }


        // 数据库获取预测一年累积的手续费总量
        BigDecimal commission = params.getGasFee();

        // 节点的收益计算
        InspireResultDto nodeInspire = new InspireResultDto();
        BigDecimal finalReleaseOng = BigDecimal.ZERO;
        BigDecimal finalCommission = BigDecimal.ZERO;
        BigDecimal foundationInspire = BigDecimal.ZERO;

        BigDecimal currentStake = new BigDecimal(initPos);
        BigDecimal nodeStake = new BigDecimal(initPos);

        if (nodeType.equals(2)) {
            BigDecimal consensusInspire = consensusInspireMap.get(CALCULATION_NODE);
            // 共识节点手续费和释放的 ONG
            finalReleaseOng = getReleaseAndCommissionOng(consensusInspire, RELEASE_ONG, totalConsensusInspire);
            finalCommission = getReleaseAndCommissionOng(consensusInspire, commission, totalConsensusInspire);
        } else if (nodeType.equals(1)) {
            // 候选节点手续费和释放的 ONG
            finalReleaseOng = getReleaseAndCommissionOng(currentStake, RELEASE_ONG, candidateTotalStake);
            finalCommission = getReleaseAndCommissionOng(currentStake, commission, candidateTotalStake);
        }

//        int now = (int) (System.currentTimeMillis() / 1000);
//        if (nodeIndex < 49 && now < ConstantParam.UTC_20210801) {
//            foundationInspire = first.multiply(currentStake).multiply(new BigDecimal(1).add(second));
//        }
        // 202512, 节点更新, 20%收益打到EOA地址做ONT/ONG流动性
        BigDecimal finalNodeReleaseOng = finalReleaseOng.multiply(nodeProportion).multiply(eightyPercent);
        BigDecimal finalNodeCommission = finalCommission.multiply(nodeProportion).multiply(eightyPercent);

        BigDecimal nodeStakeUsd = nodeStake.multiply(ont);
        BigDecimal nodeReleaseUsd = finalNodeReleaseOng.multiply(ong);
        BigDecimal nodeCommissionUsd = finalNodeCommission.multiply(ong);
        BigDecimal nodeFoundationUsd = foundationInspire.multiply(ong);


        nodeInspire.setNodeReleasedOngIncentive(finalNodeReleaseOng.setScale(4, RoundingMode.DOWN).toPlainString());
        nodeInspire.setNodeGasFeeIncentive(finalNodeCommission.setScale(4, RoundingMode.DOWN).toPlainString());
        nodeInspire.setNodeFoundationBonusIncentive(foundationInspire.setScale(4, RoundingMode.DOWN).toPlainString());

        BigDecimal nodeReleasedOngIncentiveRate = nodeReleaseUsd.divide(nodeStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        BigDecimal nodeGasFeeIncentiveRate = nodeCommissionUsd.divide(nodeStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        BigDecimal nodeFoundationBonusIncentiveRate = nodeFoundationUsd.divide(nodeStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        String nodeApr = nodeReleasedOngIncentiveRate.add(nodeGasFeeIncentiveRate).add(nodeFoundationBonusIncentiveRate).toPlainString() + "%";
        nodeInspire.setNodeReleasedOngIncentiveRate(nodeReleasedOngIncentiveRate.toPlainString() + "%");
        nodeInspire.setNodeGasFeeIncentiveRate(nodeGasFeeIncentiveRate.toPlainString() + "%");
        nodeInspire.setNodeFoundationBonusIncentiveRate(nodeFoundationBonusIncentiveRate.toPlainString() + "%");
        nodeInspire.setNodeApr(nodeApr);
        return nodeInspire;
    }

    @Override
    public InspireResultDto calculationNodeIncentivesV2(NodeInspireCalculationDto dto) {
        initSDK();
        BigDecimal oneHundred = new BigDecimal(100);
        int preConsensusCount = sdk.getPreConsensusCount();
        String publicKey = dto.getPublicKey();

        Integer nodeType = 1;
        String initPosNodeProportionStr = dto.getInitPosNodeProportion();
        String initPosProportion = initPosNodeProportionStr.replace("%", "");
        BigDecimal initPosNodeProportion = new BigDecimal(initPosProportion).divide(oneHundred, 2, RoundingMode.HALF_UP);
        String totalPosNodeProportionStr = dto.getTotalPosNodeProportion();
        String totalPosProportion = totalPosNodeProportionStr.replace("%", "");
        BigDecimal totalPosNodeProportion = new BigDecimal(totalPosProportion).divide(oneHundred, 2, RoundingMode.HALF_UP);

        List<NodeInfoOnChain> nodeInfoOnChains = nodeInfoOnChainMapper.selectAll();
        if (CollectionUtils.isEmpty(nodeInfoOnChains)) {
            return null;
        }

        Long initPos = dto.getInitPos();
        Long totalPos = dto.getTotalPos();
        boolean existNode = false;
        if (StringUtils.hasLength(publicKey)) {
            for (NodeInfoOnChain nodeInfoOnChain : nodeInfoOnChains) {
                String nodePubKey = nodeInfoOnChain.getPublicKey();
                if (nodePubKey.equalsIgnoreCase(publicKey)) {
                    nodeType = nodeInfoOnChain.getStatus();
                    if (initPos == null) {
                        initPos = nodeInfoOnChain.getInitPos();
                    }
                    if (totalPos == null) {
                        totalPos = nodeInfoOnChain.getTotalPos();
                    }
                    existNode = true;
                    break;
                }
            }
        }

        if (initPos == null || totalPos == null) {
            throw new ExplorerException(ErrorInfo.PARAM_ERROR);
        }
        if (initPos < 0 || BigDecimal.ZERO.compareTo(initPosNodeProportion) > 0 || BigDecimal.ONE.compareTo(initPosNodeProportion) < 0) {
            throw new ExplorerException(ErrorInfo.PARAM_ERROR);
        }
        if (totalPos < 0 || BigDecimal.ZERO.compareTo(totalPosNodeProportion) > 0 || new BigDecimal(1).compareTo(totalPosNodeProportion) < 0) {
            throw new ExplorerException(ErrorInfo.PARAM_ERROR);
        }

        long currentStakeLong = initPos + totalPos;
        if (!existNode) {
            publicKey = CALCULATION_NODE;
            NodeInfoOnChain theLastConsensusNode = nodeInfoOnChainMapper.selectTheLastConsensusNodeInfo(preConsensusCount);
            Long theLastConsensusNodeStake = theLastConsensusNode.getCurrentStake();
            NodeInfoOnChain newNode = new NodeInfoOnChain();
            newNode.setPublicKey(publicKey);
            newNode.setInitPos(initPos);
            newNode.setTotalPos(totalPos);
            if (currentStakeLong > theLastConsensusNodeStake) {
                nodeType = 2;
            } else {
                nodeType = 1;
            }
            newNode.setStatus(nodeType);
            newNode.setCurrentStake(currentStakeLong);
            nodeInfoOnChains.add(newNode);
        }

        nodeInfoOnChains.sort((v1, v2) -> Long.compare(v2.getInitPos() + v2.getTotalPos(), v1.getInitPos() + v1.getTotalPos()));

        List<NodeInfoOnChain> consensusNodes = new ArrayList<>();
        List<NodeInfoOnChain> candidateNodes = new ArrayList<>();
        Long top49Stake = 0L;
        int nodeIndex = 0;
        // filter consensus and candidate node
        for (int i = 0; i < nodeInfoOnChains.size(); i++) {
            NodeInfoOnChain nodeInfoOnChain = nodeInfoOnChains.get(i);
            if (i < preConsensusCount) {
                consensusNodes.add(nodeInfoOnChain);
            } else {
                candidateNodes.add(nodeInfoOnChain);
            }
            if (i < 49) {
                Long currentStake = nodeInfoOnChain.getCurrentStake();
                top49Stake += currentStake;
            }
            if (publicKey.equals(nodeInfoOnChain.getPublicKey())) {
                nodeIndex = i;
            }
        }

        // Top 49 节点的质押总和
        BigDecimal topStake = new BigDecimal(top49Stake);

        // 第一轮
        BigDecimal first = new BigDecimal(10000000).divide(topStake, 12, RoundingMode.HALF_UP);
        // 第二轮 数据库获取
        List<InspireCalculationParams> inspireCalculationParams = inspireCalculationParamsMapper.selectAll();
        if (CollectionUtils.isEmpty(inspireCalculationParams)) {
            return null;
        }
        InspireCalculationParams params = inspireCalculationParams.get(0);
        BigDecimal totalFpFu = params.getTotalFpFu();
        BigDecimal totalSr = params.getTotalSr();
        BigDecimal ont = params.getOntPrice();
        BigDecimal ong = params.getOngPrice();
        BigDecimal subtract = topStake.subtract(totalFpFu);
        BigDecimal second = totalSr.divide(subtract, 12, RoundingMode.HALF_UP);

        //  候选节点的质押总和
        BigDecimal candidateTotalStake = getTotalStake(candidateNodes);

        BigDecimal consensusTotalStake = getTotalStake(consensusNodes);
        BigDecimal consensusCount = new BigDecimal(consensusNodes.size());
        //  共识节点的平均质押量
        BigDecimal consensusAverageStake = consensusTotalStake.divide(consensusCount, 12, RoundingMode.HALF_UP);

        // A 为所有共识节点的激励系数总和
        Map<String, BigDecimal> consensusInspireMap = new HashMap<>();
        BigDecimal totalConsensusInspire = BigDecimal.ZERO;
        if (nodeType.equals(2)) {
            totalConsensusInspire = getConsensusInspire(consensusAverageStake, consensusInspireMap, consensusNodes);
        }


        // 数据库获取预测一年累积的手续费总量
        BigDecimal commission = params.getGasFee();

        // 节点的收益计算
        InspireResultDto nodeInspire = new InspireResultDto();
        BigDecimal finalReleaseOng = BigDecimal.ZERO;
        BigDecimal finalCommission = BigDecimal.ZERO;
        BigDecimal foundationInspire = BigDecimal.ZERO;

        BigDecimal currentStake = new BigDecimal(currentStakeLong);
        BigDecimal nodeStake = new BigDecimal(initPos);
        BigDecimal userStake = new BigDecimal(totalPos);
        if (BigDecimal.ZERO.compareTo(nodeStake) == 0) {
            nodeStake = BigDecimal.ONE;
        }
        if (BigDecimal.ZERO.compareTo(userStake) == 0) {
            userStake = BigDecimal.ONE;
        }
        BigDecimal nodeStakePercent = nodeStake.divide(currentStake, 4, RoundingMode.DOWN);
        BigDecimal userStakePercent = BigDecimal.ONE.subtract(nodeStakePercent);

        if (nodeType.equals(2)) {
            BigDecimal consensusInspire = consensusInspireMap.get(publicKey);
            // 共识节点手续费和释放的 ONG
            // 202512, 节点更新, 20%收益打到EOA地址做ONT/ONG流动性
            finalReleaseOng = getReleaseAndCommissionOng(consensusInspire, RELEASE_ONG, totalConsensusInspire).multiply(eightyPercent);
            finalCommission = getReleaseAndCommissionOng(consensusInspire, commission, totalConsensusInspire).multiply(eightyPercent);
        } else if (nodeType.equals(1)) {
            // 候选节点手续费和释放的 ONG
            // 202512, 节点更新, 20%收益打到EOA地址做ONT/ONG流动性
            finalReleaseOng = getReleaseAndCommissionOng(currentStake, RELEASE_ONG, candidateTotalStake).multiply(eightyPercent);
            finalCommission = getReleaseAndCommissionOng(currentStake, commission, candidateTotalStake).multiply(eightyPercent);
        }

//        int now = (int) (System.currentTimeMillis() / 1000);
//        if (nodeIndex < 49 && now < ConstantParam.UTC_20210801) {
//            foundationInspire = first.multiply(currentStake).multiply(new BigDecimal(1).add(second));
//        }
        BigDecimal nodeIncentivePercent = nodeStakePercent.multiply(initPosNodeProportion).add(userStakePercent.multiply(totalPosNodeProportion));
        BigDecimal finalNodeReleaseOng = finalReleaseOng.multiply(nodeIncentivePercent);
        BigDecimal finalNodeCommission = finalCommission.multiply(nodeIncentivePercent);
        BigDecimal finalUserReleaseOng = finalReleaseOng.subtract(finalNodeReleaseOng);
        BigDecimal finalUserCommission = finalCommission.subtract(finalNodeCommission);

        BigDecimal nodeStakeUsd = nodeStake.multiply(ont);
        BigDecimal nodeReleaseUsd = finalNodeReleaseOng.multiply(ong);
        BigDecimal nodeCommissionUsd = finalNodeCommission.multiply(ong);
        BigDecimal nodeFoundationUsd = foundationInspire.multiply(ong);

        BigDecimal userStakeUsd = userStake.multiply(ont);
        BigDecimal userReleaseUsd = finalUserReleaseOng.multiply(ong);
        BigDecimal userCommissionUsd = finalUserCommission.multiply(ong);

        String nodeTotalIncentive = finalNodeReleaseOng.add(finalNodeCommission).add(foundationInspire).stripTrailingZeros().toPlainString();
        nodeInspire.setNodeReleasedOngIncentive(finalNodeReleaseOng.setScale(4, RoundingMode.DOWN).toPlainString());
        nodeInspire.setNodeGasFeeIncentive(finalNodeCommission.setScale(4, RoundingMode.DOWN).toPlainString());
        nodeInspire.setNodeFoundationBonusIncentive(foundationInspire.setScale(4, RoundingMode.DOWN).toPlainString());
        nodeInspire.setNodeTotalIncentive(nodeTotalIncentive);

        String userTotalIncentive = finalUserReleaseOng.add(finalUserCommission).stripTrailingZeros().toPlainString();
        nodeInspire.setUserReleasedOngIncentive(finalUserReleaseOng.setScale(4, RoundingMode.DOWN).toPlainString());
        nodeInspire.setUserGasFeeIncentive(finalUserCommission.setScale(4, RoundingMode.DOWN).toPlainString());
        nodeInspire.setUserFoundationBonusIncentive(BigDecimal.ZERO.setScale(4, RoundingMode.DOWN).toPlainString());
        nodeInspire.setUserTotalIncentive(userTotalIncentive);

        BigDecimal nodeReleasedOngIncentiveRate = nodeReleaseUsd.divide(nodeStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        BigDecimal nodeGasFeeIncentiveRate = nodeCommissionUsd.divide(nodeStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        BigDecimal nodeFoundationBonusIncentiveRate = nodeFoundationUsd.divide(nodeStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        String nodeApr = nodeReleasedOngIncentiveRate.add(nodeGasFeeIncentiveRate).add(nodeFoundationBonusIncentiveRate).toPlainString() + "%";

        nodeInspire.setNodeReleasedOngIncentiveRate(nodeReleasedOngIncentiveRate.toPlainString() + "%");
        nodeInspire.setNodeGasFeeIncentiveRate(nodeGasFeeIncentiveRate.toPlainString() + "%");
        nodeInspire.setNodeFoundationBonusIncentiveRate(nodeFoundationBonusIncentiveRate.toPlainString() + "%");
        nodeInspire.setNodeApr(nodeApr);

        BigDecimal userReleasedOngIncentiveRate = userReleaseUsd.divide(userStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        BigDecimal userGasFeeIncentiveRate = userCommissionUsd.divide(userStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        BigDecimal userFoundationBonusIncentiveRate = BigDecimal.ZERO.divide(userStakeUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
        String userApr = userReleasedOngIncentiveRate.add(userGasFeeIncentiveRate).add(userFoundationBonusIncentiveRate).toPlainString() + "%";

        nodeInspire.setUserReleasedOngIncentiveRate(userReleasedOngIncentiveRate.toPlainString() + "%");
        nodeInspire.setUserGasFeeIncentiveRate(userGasFeeIncentiveRate.toPlainString() + "%");
        nodeInspire.setUserFoundationBonusIncentiveRate(userFoundationBonusIncentiveRate.toPlainString() + "%");
        nodeInspire.setUserApr(userApr);

        return nodeInspire;
    }

    @Override
    public InspireResultDto calculationUserIncentives(UserInspireCalculationDto dto) throws SDKException {
        String[] nodeSplit = paramsConfig.FOUNDATION_NODES.split(",");
        List<String> foundationNodes = Arrays.asList(nodeSplit);
        String[] addressSplit = paramsConfig.FOUNDATION_ADDRESSES.split(",");
        List<String> foundationAddresses = Arrays.asList(addressSplit);

        Long nodeAddAmount = Optional.ofNullable(dto.getNodeAddAmount()).orElse(0L);
        Long stakeAmount = Optional.ofNullable(dto.getStakeAmount()).orElse(0L);
        String publicKey = dto.getPublicKey();
        if (nodeAddAmount <= 0 && stakeAmount <= 0) {
            throw new ExplorerException(ErrorInfo.PARAM_ERROR);
        }

        Long oldCurrentStake = 0L;
        Long newCurrentStake = 0L;
        initSDK();
        int preConsensusCount = sdk.getPreConsensusCount();
        NodeInfoOnChain theLastConsensusNode = nodeInfoOnChainMapper.selectTheLastConsensusNodeInfo(preConsensusCount);
        String theLastConsensusNodePublicKey = theLastConsensusNode.getPublicKey();
        Long theLastConsensusNodeStake = theLastConsensusNode.getCurrentStake();
        List<NodeInfoOnChain> nodeInfoOnChains = nodeInfoOnChainMapper.selectAll();
        if (CollectionUtils.isEmpty(nodeInfoOnChains)) {
            return null;
        }
        NodeInfoOnChain calculationNode = null;
        for (NodeInfoOnChain one : nodeInfoOnChains) {
            if (one.getPublicKey().equals(publicKey)) {
                oldCurrentStake = one.getCurrentStake();
                Long initPos = one.getInitPos();
                Long newInitPos = initPos + nodeAddAmount;
                Long totalPos = one.getTotalPos();
                Long maxAuthorize = one.getMaxAuthorize();
                Long allowMaxStake = maxAuthorize - totalPos;
                long originAddNewUserStake = totalPos + stakeAmount;
                Long newTotalPos = originAddNewUserStake > maxAuthorize ? Math.max(totalPos, maxAuthorize) : originAddNewUserStake;
                if (stakeAmount > allowMaxStake) {
                    stakeAmount = Math.max(0, allowMaxStake);
                }

                newCurrentStake = newInitPos + newTotalPos;
                one.setInitPos(newInitPos);
                one.setTotalPos(newTotalPos);
                one.setCurrentStake(newCurrentStake);
                // 候选节点顶掉共识的情况
                if ((newCurrentStake > theLastConsensusNodeStake)
                        || (newCurrentStake.equals(theLastConsensusNodeStake) && publicKey.compareTo(theLastConsensusNodePublicKey) == 1)) {

                    one.setStatus(2);
                    if (!publicKey.equals(theLastConsensusNodePublicKey)) {
                        for (NodeInfoOnChain consensus : nodeInfoOnChains) {
                            if (consensus.getPublicKey().equals(theLastConsensusNodePublicKey)) {
                                consensus.setStatus(1);
                                break;
                            }
                        }
                    }
                }
                calculationNode = one;
                break;
            }
        }

        if (calculationNode == null) {
            throw new ExplorerException(ErrorInfo.NOT_REGISTRY);
        }
        nodeInfoOnChains.sort((v1, v2) -> Long.compare(v2.getInitPos() + v2.getTotalPos(), v1.getInitPos() + v1.getTotalPos()));
        BigDecimal stakeAmountDecimal = new BigDecimal(stakeAmount);

        List<NodeInfoOnChain> consensusNodes = new ArrayList<>();
        List<NodeInfoOnChain> candidateNodes = new ArrayList<>();
        Long top49Stake = 0L;

        BigDecimal oldSr = BigDecimal.ZERO;
        BigDecimal newSr = BigDecimal.ZERO;
        String initProportion = calculationNode.getNodeProportion().replace("%", "");
        String stakeProportion = calculationNode.getUserProportion().replace("%", "");
        BigDecimal initUserProportion = new BigDecimal(initProportion).divide(new BigDecimal(100), 2, RoundingMode.HALF_UP);
        BigDecimal initNodeProportion = new BigDecimal(1).subtract(initUserProportion);
        BigDecimal stakeUserProportion = new BigDecimal(stakeProportion).divide(new BigDecimal(100), 2, RoundingMode.HALF_UP);
        BigDecimal stakeNodeProportion = new BigDecimal(1).subtract(stakeUserProportion);
        if (foundationNodes.contains(publicKey)) {
            initSDK();
            Long fu = 0L;
            Long fp = calculationNode.getInitPos();
            for (String address : foundationAddresses) {
                Address addr = Address.decodeBase58(address);
                String authorizeInfo = sdk.getAuthorizeInfo(publicKey, addr);
                Long consensusPos = 0L;
                if (!StringUtils.isEmpty(authorizeInfo)) {
                    consensusPos = JSONObject.parseObject(authorizeInfo).getLong("consensusPos");
                }
                fu += consensusPos;
            }

            // old sr
            BigDecimal decimal1 = initUserProportion.multiply(new BigDecimal(fu * oldCurrentStake)).divide(new BigDecimal(oldCurrentStake - fp), 12, RoundingMode.HALF_UP);
            BigDecimal subtract1 = new BigDecimal(1).subtract(initUserProportion);
            BigDecimal decimal2 = new BigDecimal(fp).multiply(subtract1);
            oldSr = decimal1.add(decimal2);

            // new sr
            BigDecimal decimal3 = initUserProportion.multiply(new BigDecimal(fu * newCurrentStake)).divide(new BigDecimal(newCurrentStake - fp), 12, RoundingMode.HALF_UP);
            BigDecimal subtract2 = new BigDecimal(1).subtract(initUserProportion);
            BigDecimal decimal4 = new BigDecimal(fp).multiply(subtract2);
            newSr = decimal3.add(decimal4);
        }

        // filter consensus and candidate node
        for (int i = 0; i < nodeInfoOnChains.size(); i++) {
            NodeInfoOnChain nodeInfoOnChain = nodeInfoOnChains.get(i);
            if (i < preConsensusCount) {
                consensusNodes.add(nodeInfoOnChain);
            } else {
                candidateNodes.add(nodeInfoOnChain);
            }

            if (i < 49) {
                Long currentStake = nodeInfoOnChain.getCurrentStake();
                top49Stake += currentStake;
            }
        }

        // Top 49 节点的质押总和
        BigDecimal topStake = new BigDecimal(top49Stake);

        // 第一轮
        BigDecimal first = new BigDecimal(10000000).divide(topStake, 12, RoundingMode.HALF_UP);
        // 第二轮 数据库获取
        List<InspireCalculationParams> inspireCalculationParams = inspireCalculationParamsMapper.selectAll();
        if (CollectionUtils.isEmpty(inspireCalculationParams)) {
            return null;
        }
        InspireCalculationParams params = inspireCalculationParams.get(0);
        BigDecimal totalFpFu = params.getTotalFpFu();
        BigDecimal totalSr = params.getTotalSr();
        totalSr = totalSr.subtract(oldSr).add(newSr);
        BigDecimal ont = params.getOntPrice();
        BigDecimal ong = params.getOngPrice();
        BigDecimal subtract = topStake.subtract(totalFpFu);
        BigDecimal second = totalSr.divide(subtract, 12, RoundingMode.HALF_UP);

        //  候选节点的质押总和
        BigDecimal candidateTotalStake = getTotalStake(candidateNodes);

        BigDecimal consensusTotalStake = getTotalStake(consensusNodes);
        BigDecimal consensusCount = new BigDecimal(consensusNodes.size());
        //  共识节点的平均质押量
        BigDecimal consensusAverageStake = consensusTotalStake.divide(consensusCount, 12, RoundingMode.HALF_UP);

        // A 为所有共识节点的激励系数总和
        Map<String, BigDecimal> consensusInspireMap = new HashMap<>();
        BigDecimal totalConsensusInspire = getConsensusInspire(consensusAverageStake, consensusInspireMap, consensusNodes);


        // 数据库获取预测一年累积的手续费总量
        BigDecimal commission = params.getGasFee();

        // 节点的收益计算
        BigDecimal oneHundred = new BigDecimal(100);

        InspireResultDto nodeInspire = new InspireResultDto();
        BigDecimal finalReleaseOng = BigDecimal.ZERO;
        BigDecimal finalCommission = BigDecimal.ZERO;
        BigDecimal userFoundationInspire = BigDecimal.ZERO;
        BigDecimal nodeFoundationInspire = BigDecimal.ZERO;

        Integer status = calculationNode.getStatus();

        BigDecimal currentStake = new BigDecimal(calculationNode.getCurrentStake());
        Long totalPos1 = calculationNode.getTotalPos();
        Long initPos = calculationNode.getInitPos();
        BigDecimal totalPos = new BigDecimal(totalPos1);
        BigDecimal nodeStake = new BigDecimal(initPos);

        if (status.equals(2)) {
            BigDecimal consensusInspire = consensusInspireMap.get(publicKey);
            // 共识节点手续费和释放的 ONG
            // 202512, 节点更新, 20%收益打到EOA地址做ONT/ONG流动性
            finalReleaseOng = getReleaseAndCommissionOng(consensusInspire, RELEASE_ONG, totalConsensusInspire).multiply(eightyPercent);
            finalCommission = getReleaseAndCommissionOng(consensusInspire, commission, totalConsensusInspire).multiply(eightyPercent);
        } else if (status.equals(1)) {
            // 候选节点手续费和释放的 ONG
            // 202512, 节点更新, 20%收益打到EOA地址做ONT/ONG流动性
            finalReleaseOng = getReleaseAndCommissionOng(currentStake, RELEASE_ONG, candidateTotalStake).multiply(eightyPercent);
            finalCommission = getReleaseAndCommissionOng(currentStake, commission, candidateTotalStake).multiply(eightyPercent);
        }
        int now = (int) (System.currentTimeMillis() / 1000);
        if (foundationNodes.contains(publicKey) && now < ConstantParam.UTC_20210801) {
            BigDecimal fp = new BigDecimal(calculationNode.getInitPos());
            BigDecimal siSubFp = currentStake.subtract(fp);
            // 用户收益
            BigDecimal siPb = currentStake.multiply(initUserProportion);
            BigDecimal add = siPb.divide(siSubFp, 12, RoundingMode.HALF_UP).add(second);
            userFoundationInspire = first.multiply(stakeAmountDecimal).multiply(add);
        }
        if (totalPos.compareTo(BigDecimal.ZERO) == 0) {
            totalPos = new BigDecimal(1);
        }
        BigDecimal userStakePercentInTotalPos = stakeAmountDecimal.divide(totalPos, 12, RoundingMode.HALF_UP);
        BigDecimal initPercent = nodeStake.divide(currentStake, 12, RoundingMode.HALF_UP);
        BigDecimal stakePercent = totalPos.divide(currentStake, 12, RoundingMode.HALF_UP);

        BigDecimal initPartFinalReleaseOng = finalReleaseOng.multiply(initPercent);
        BigDecimal stakePartFinalReleaseOng = finalReleaseOng.multiply(stakePercent);

        BigDecimal initPartFinalCommission = finalCommission.multiply(initPercent);
        BigDecimal stakePartFinalCommission = finalCommission.multiply(stakePercent);

        BigDecimal finalNodeReleaseOng = ((initPartFinalReleaseOng.multiply(initNodeProportion)).add((stakePartFinalReleaseOng.multiply(stakeNodeProportion))));
        BigDecimal finalUserReleaseOng = ((initPartFinalReleaseOng.multiply(initUserProportion)).add((stakePartFinalReleaseOng.multiply(stakeUserProportion)))).multiply(userStakePercentInTotalPos);
        BigDecimal finalNodeCommission = ((initPartFinalCommission.multiply(initNodeProportion)).add((stakePartFinalCommission.multiply(stakeNodeProportion))));
        BigDecimal finalUserCommission = ((initPartFinalCommission.multiply(initUserProportion)).add((stakePartFinalCommission.multiply(stakeUserProportion)))).multiply(userStakePercentInTotalPos);

        BigDecimal nodeStakeAmountUsd = nodeStake.multiply(ont);
        BigDecimal nodeReleaseUsd = finalNodeReleaseOng.multiply(ong);
        BigDecimal nodeCommissionUsd = finalNodeCommission.multiply(ong);
        BigDecimal nodeFoundationUsd = nodeFoundationInspire.multiply(ong);
        BigDecimal userStakeAmountUsd = stakeAmountDecimal.multiply(ont);
        BigDecimal userReleaseUsd = finalUserReleaseOng.multiply(ong);
        BigDecimal userCommissionUsd = finalUserCommission.multiply(ong);
        BigDecimal userFoundationUsd = userFoundationInspire.multiply(ong);

        if (initPos > 0) {
            nodeInspire.setNodeReleasedOngIncentive(finalNodeReleaseOng.setScale(4, RoundingMode.DOWN).toPlainString());
            nodeInspire.setNodeGasFeeIncentive(finalNodeCommission.setScale(4, RoundingMode.DOWN).toPlainString());
            nodeInspire.setNodeFoundationBonusIncentive(nodeFoundationInspire.setScale(4, RoundingMode.DOWN).toPlainString());
            BigDecimal nodeReleasedOngIncentiveRate = nodeReleaseUsd.divide(nodeStakeAmountUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
            BigDecimal nodeGasFeeIncentiveRate = nodeCommissionUsd.divide(nodeStakeAmountUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
            BigDecimal nodeFoundationBonusIncentiveRate = nodeFoundationUsd.divide(nodeStakeAmountUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
            String nodeApr = nodeReleasedOngIncentiveRate.add(nodeGasFeeIncentiveRate).add(nodeFoundationBonusIncentiveRate).toPlainString() + "%";
            nodeInspire.setNodeReleasedOngIncentiveRate(nodeReleasedOngIncentiveRate.toPlainString() + "%");
            nodeInspire.setNodeGasFeeIncentiveRate(nodeGasFeeIncentiveRate.toPlainString() + "%");
            nodeInspire.setNodeFoundationBonusIncentiveRate(nodeFoundationBonusIncentiveRate.toPlainString() + "%");
            nodeInspire.setNodeApr(nodeApr);
        }
        Long maxAuthorize = calculationNode.getMaxAuthorize();
        // 考虑此节点用户质押部分满了的情况,此时用户不能再进行质押,收益为0
        if (maxAuthorize == 0 || totalPos1 == 0 || stakeAmount == 0) {
            nodeInspire.setUserReleasedOngIncentive("0");
            nodeInspire.setUserGasFeeIncentive("0");
            nodeInspire.setUserFoundationBonusIncentive("0");
            nodeInspire.setUserReleasedOngIncentiveRate("0.00%");
            nodeInspire.setUserGasFeeIncentiveRate("0.00%");
            nodeInspire.setUserFoundationBonusIncentiveRate("0.00%");
            nodeInspire.setUserApr("0.00%");
        } else {
            nodeInspire.setUserReleasedOngIncentive(finalUserReleaseOng.setScale(4, RoundingMode.DOWN).toPlainString());
            nodeInspire.setUserGasFeeIncentive(finalUserCommission.setScale(4, RoundingMode.DOWN).toPlainString());
            nodeInspire.setUserFoundationBonusIncentive(userFoundationInspire.setScale(4, RoundingMode.DOWN).toPlainString());
            BigDecimal userReleasedOngIncentiveRate = userReleaseUsd.divide(userStakeAmountUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
            BigDecimal userGasFeeIncentiveRate = userCommissionUsd.divide(userStakeAmountUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
            BigDecimal userFoundationBonusIncentiveRate = userFoundationUsd.divide(userStakeAmountUsd, 12, RoundingMode.HALF_UP).multiply(oneHundred).setScale(2, RoundingMode.HALF_UP);
            String userApr = userReleasedOngIncentiveRate.add(userGasFeeIncentiveRate).add(userFoundationBonusIncentiveRate).toPlainString() + "%";
            nodeInspire.setUserReleasedOngIncentiveRate(userReleasedOngIncentiveRate.toPlainString() + "%");
            nodeInspire.setUserGasFeeIncentiveRate(userGasFeeIncentiveRate.toPlainString() + "%");
            nodeInspire.setUserFoundationBonusIncentiveRate(userFoundationBonusIncentiveRate.toPlainString() + "%");
            nodeInspire.setUserApr(userApr);
        }

        return nodeInspire;
    }

    private BigDecimal getTotalStake(List<NodeInfoOnChain> nodes) {
        Long totalStake = 0L;
        for (NodeInfoOnChain node : nodes) {
            Long currentStake = node.getCurrentStake();
            totalStake += currentStake;
        }
        return new BigDecimal(totalStake);
    }

    private BigDecimal getConsensusInspire(BigDecimal consensusAverageStake, Map<String, BigDecimal> consensusInspireMap, List<NodeInfoOnChain> consensusNodes) {
        BigDecimal totalConsensusInspire = BigDecimal.ZERO;
        for (NodeInfoOnChain nodeInfoOnChain : consensusNodes) {
            Long currentStake = nodeInfoOnChain.getCurrentStake();
            String publicKey = nodeInfoOnChain.getPublicKey();
            BigDecimal xi = new BigDecimal(currentStake * 0.5).divide(consensusAverageStake, 12, BigDecimal.ROUND_HALF_UP);
            double pow = Math.pow(Math.E, (BigDecimal.ZERO.subtract(xi)).doubleValue());
            BigDecimal consensusInspire = xi.multiply(new BigDecimal(pow)).setScale(12, BigDecimal.ROUND_HALF_UP);
            consensusInspireMap.put(publicKey, consensusInspire);
            totalConsensusInspire = totalConsensusInspire.add(consensusInspire);
        }
        return totalConsensusInspire;
    }

    private BigDecimal getReleaseAndCommissionOng(BigDecimal value, BigDecimal ong, BigDecimal totalConsensusInspire) {
        return new BigDecimal(0.5).multiply(ong).multiply(value).divide(totalConsensusInspire, 12, BigDecimal.ROUND_HALF_UP);
    }

    @Override
    public PageResponseBean getNodeCycleData(Integer pageNum, Integer pageSize) {
        int start = Math.max(pageSize * (pageNum - 1), 0);
        int count = nodeCycleMapper.selectNodeCycleCount();
        List<NodeCycle> result = nodeCycleMapper.selectAllCycleData(start, pageSize);
        return new PageResponseBean(result, count);
    }

    @Override
    public PageResponseBean getNodeCycleByPubKey(String publicKey, Integer pageNum, Integer pageSize) {
        int start = Math.max(pageSize * (pageNum - 1), 0);
        int count = nodeCycleMapper.selectNodeCycleCountByPublicKey(publicKey);
        List<NodeCycle> result = nodeCycleMapper.selectCycleByPubKey(publicKey, start, pageSize);
        try {
            initSDK();
            String attributesStr = sdk.getAttributes(publicKey);
            if (StringUtils.hasLength(attributesStr)) {
                JSONObject attributes = JSONObject.parseObject(attributesStr);
                String tPeerCost = (100 - attributes.getLong("tPeerCost")) + "%";
                String t1PeerCost = (100 - attributes.getLong("t1PeerCost")) + "%";
                String t2PeerCost = (100 - attributes.getLong("t2PeerCost")) + "%";
                String tStakeCost = (100 - attributes.getLong("tStakeCost")) + "%";
                String t1StakeCost = (100 - attributes.getLong("t1StakeCost")) + "%";
                String t2StakeCost = (100 - attributes.getLong("t2StakeCost")) + "%";
                if (result.size() > 0) {
                    NodeCycle nodeCycleT = result.get(0);
                    nodeCycleT.setNodeProportionT(tPeerCost);
                    nodeCycleT.setUserProportionT(tStakeCost);
                    nodeCycleT.setNodeProportionT2(t2PeerCost);
                    nodeCycleT.setUserProportionT2(t2StakeCost);
                    if (result.size() == 1) {
                        // new register node
                        NodeCycle simulatePreNodeCycle = new NodeCycle();
                        Integer cycle = nodeCycleT.getCycle();
                        BeanUtils.copyProperties(nodeCycleT, simulatePreNodeCycle);
                        simulatePreNodeCycle.setCycle(cycle - 1);
                        simulatePreNodeCycle.setNodeProportionT2(t1PeerCost);
                        simulatePreNodeCycle.setUserProportionT2(t1StakeCost);
                        result.add(simulatePreNodeCycle);
                        count++;
                    }
                }
            }
        } catch (Exception e) {

        }
        return new PageResponseBean(result, count);

    }

    @Override
    public PageResponseBean getNodesByFilter(NodesInfoDto dto) {
        String dtoName = dto.getName();
        Integer isStake = dto.getIsStake();
        Integer nodeType = dto.getNodeType();
        String publicKey = "";
        String address = "";
        String name = "";

        if (dtoName.length() == 66) {
            publicKey = dtoName;
        } else if (dtoName.length() == 34) {
            address = dtoName;
        } else {
            name = dtoName;
        }

        List<NodeInfoOnChainDto> nodeInfoOnChainList = nodeInfoOnChainMapper.selectNodesByFilter(publicKey, address, name, nodeType, isStake);
        Map<String, NodeInfoOnChain> nodeInfoOnChainMap = new HashMap<>();
        nodeInfoOnChainList.forEach(item -> nodeInfoOnChainMap.put(item.getPublicKey(), item));

        List<Integer> tagList = dto.getTagList();
        List<NodesInfoRespDto> respDtoList = new ArrayList<>();
        List<NodeInfoOffChain> nodeInfoOffChains = nodeInfoOffChainMapper.selectAll();

        // get address inspire
        List<NodeInspire> nodeInspires = nodeInspireMapper.selectAll();
        Map<String, NodeInspire> nodeInspireMap = new HashMap<>();
        nodeInspires.forEach(nodeInspire -> nodeInspireMap.put(nodeInspire.getPublicKey(), nodeInspire));

        if (tagList.size() != 0) {
            outer:
            for (NodeInfoOffChain nodeInfoOffChain : nodeInfoOffChains) {
                if (nodeInfoOnChainMap.containsKey(nodeInfoOffChain.getPublicKey())) {
                    // 筛选出tagList中总的选项, 并且每个节点都满足这些选择, 取交集
                    List<Integer> currentTag = new ArrayList<>();
                    if (nodeInfoOffChain.getBadActor() == 1) {
                        currentTag.add(0);
                    }
                    if (nodeInfoOffChain.getFeeSharingRatio() == 1) {
                        currentTag.add(1);
                    }
                    if (nodeInfoOffChain.getRisky() == 1) {
                        currentTag.add(2);
                    }
                    if (nodeInfoOffChain.getOntologyHarbinger() == 1) {
                        currentTag.add(3);
                    }
                    for (Integer verification : tagList) {
                        if (!currentTag.contains(verification)) {
                            continue outer;
                        }
                    }
                    NodeInfoOnChain nodeInfoOnChain = nodeInfoOnChainMap.get(nodeInfoOffChain.getPublicKey());
                    NodesInfoRespDto infoRespDto = NodesInfoRespDto.builder().publicKey(nodeInfoOffChain.getPublicKey()).address(nodeInfoOffChain.getAddress()).name(nodeInfoOffChain.getName())
                            .currentStake(nodeInfoOnChain.getCurrentStake()).totalStake(nodeInfoOnChain.getInitPos() + nodeInfoOnChain.getMaxAuthorize()).progress(nodeInfoOnChain.getProgress())
                            .feeSharingRatio(nodeInfoOffChain.getFeeSharingRatio()).ontologyHarbinger(nodeInfoOffChain.getOntologyHarbinger()).risky(nodeInfoOffChain.getRisky()).badActor(nodeInfoOffChain.getBadActor())
                            .build();
                    NodeInspire nodeInspire = nodeInspireMap.get(infoRespDto.getPublicKey());
                    if (nodeInspire == null) {
                        continue;
                    }
                    String userFoundationBonusIncentiveRate = nodeInspire.getUserFoundationBonusIncentiveRate();
                    String userGasFeeIncentiveRate = nodeInspire.getUserGasFeeIncentiveRate();
                    String userReleasedOngIncentiveRate = nodeInspire.getUserReleasedOngIncentiveRate();
                    double userFoundationRate = Double.parseDouble(userFoundationBonusIncentiveRate.replaceAll("%", ""));
                    double userGasFeeRate = Double.parseDouble(userGasFeeIncentiveRate.replaceAll("%", ""));
                    double userReleasedOngRate = Double.parseDouble(userReleasedOngIncentiveRate.replaceAll("%", ""));
                    infoRespDto.setAnnualizedRate(userFoundationRate + userGasFeeRate + userReleasedOngRate + "%");
                    respDtoList.add(infoRespDto);
                }
            }
        } else {
            for (NodeInfoOffChain nodeInfoOffChain : nodeInfoOffChains) {
                if (nodeInfoOnChainMap.containsKey(nodeInfoOffChain.getPublicKey())) {
                    NodeInfoOnChain nodeInfoOnChain = nodeInfoOnChainMap.get(nodeInfoOffChain.getPublicKey());
                    NodesInfoRespDto infoRespDto = NodesInfoRespDto.builder().publicKey(nodeInfoOffChain.getPublicKey()).address(nodeInfoOffChain.getAddress()).name(nodeInfoOffChain.getName())
                            .currentStake(nodeInfoOnChain.getCurrentStake()).totalStake(nodeInfoOnChain.getInitPos() + nodeInfoOnChain.getMaxAuthorize()).progress(nodeInfoOnChain.getProgress())
                            .feeSharingRatio(nodeInfoOffChain.getFeeSharingRatio()).ontologyHarbinger(nodeInfoOffChain.getOntologyHarbinger()).risky(nodeInfoOffChain.getRisky()).badActor(nodeInfoOffChain.getBadActor())
                            .build();
                    NodeInspire nodeInspire = nodeInspireMap.get(infoRespDto.getPublicKey());
                    if (nodeInspire == null) {
                        continue;
                    }
                    String userFoundationBonusIncentiveRate = nodeInspire.getUserFoundationBonusIncentiveRate();
                    String userGasFeeIncentiveRate = nodeInspire.getUserGasFeeIncentiveRate();
                    String userReleasedOngIncentiveRate = nodeInspire.getUserReleasedOngIncentiveRate();
                    double userFoundationRate = Double.parseDouble(userFoundationBonusIncentiveRate.replaceAll("%", ""));
                    double userGasFeeRate = Double.parseDouble(userGasFeeIncentiveRate.replaceAll("%", ""));
                    double userReleasedOngRate = Double.parseDouble(userReleasedOngIncentiveRate.replaceAll("%", ""));
                    infoRespDto.setAnnualizedRate(userFoundationRate + userGasFeeRate + userReleasedOngRate + "%");
                    respDtoList.add(infoRespDto);
                }
            }
        }


        if (dto.getOrderType() == 1) {
            // order by annualizedRate desc
            respDtoList.sort((o1, o2) -> {
                BigDecimal o1AnnualizedRate = new BigDecimal(o1.getAnnualizedRate().replace("%", ""));
                BigDecimal o2AnnualizedRate = new BigDecimal(o2.getAnnualizedRate().replace("%", ""));
                int compareByAnnualizedRate = o2AnnualizedRate.compareTo(o1AnnualizedRate);
                BigDecimal o1Progress = new BigDecimal(o1.getProgress().replace("%", ""));
                BigDecimal o2Progress = new BigDecimal(o2.getProgress().replace("%", ""));
                if (ConstantParam.ONE_HUNDRED.compareTo(o1Progress) == 0 || ConstantParam.ONE_HUNDRED.compareTo(o2Progress) == 0) {
                    if (o1Progress.compareTo(o2Progress) == 0) {
                        return compareByAnnualizedRate;
                    } else {
                        return ConstantParam.ONE_HUNDRED.compareTo(o1Progress) == 0 ? 1 : -1;
                    }
                } else {
                    if (compareByAnnualizedRate == 0) {
                        return -1;
                    } else {
                        return compareByAnnualizedRate;
                    }
                }
            });
        } else if (dto.getOrderType() == 2) {
            // order by current stake desc
            respDtoList = respDtoList.stream().sorted(Comparator.comparingLong(NodesInfoRespDto::getCurrentStake).reversed()).collect(Collectors.toList());
        }

        int respSize = respDtoList.size();
        int start = Math.max(dto.getPageSize() * (dto.getPageNumber() - 1), 0);
        Integer pageSize = dto.getPageSize();
        if (start >= respSize) {
            return new PageResponseBean(new ArrayList<>(), respSize);
        } else {
            return new PageResponseBean(respDtoList.subList(start, Math.min(start + pageSize, respSize)), respSize);
        }
    }

    @Override
    public ResponseBean getAddressRegisterNodeList(String address) {
        Address addr;
        try {
            addr = Address.decodeBase58(address);
        } catch (Exception e) {
            return new ResponseBean(ErrorInfo.PARAM_ERROR.code(), ErrorInfo.PARAM_ERROR.desc(), null);
        }
        RegisterNodeDto result = new RegisterNodeDto();
        initSDK();
        try {
            String splitFeeStr = sdk.getSplitFee(address);
            if (StringUtils.hasLength(splitFeeStr)) {
                JSONObject splitFee = JSONObject.parseObject(splitFeeStr);
                String reward = splitFee.getBigDecimal("amount").divide(ConstantParam.NINE_BIT_DECIMAL, 9, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
                result.setReward(reward);
            }
        } catch (Exception e) {
            log.error("getAddressRegisterNodeInfo error:{},{}", address, e.getMessage());
        }

        List<NodeInfoOffChain> registerNodeList = nodeInfoOffChainMapper.selectAllRegisterNodeInfo(address);
        List<NodeInfoOffChain> list = Collections.emptyList();
        if (!CollectionUtils.isEmpty(registerNodeList)) {
            list = new ArrayList<>();
            try {
                Map peerPoolMap = sdk.getPeerPoolMap();
                for (NodeInfoOffChain registerNodeInfo : registerNodeList) {
                    String publicKey = registerNodeInfo.getPublicKey();
                    long initPos = 0;
                    long totalPos = 0;
                    // status:1-在线;2-正在退出;3-已退出
                    int status = 3;
                    if (peerPoolMap.containsKey(publicKey) || peerPoolMap.containsKey(publicKey.toUpperCase())) {
                        PeerPoolItem item = (PeerPoolItem) peerPoolMap.get(publicKey);
                        if (item == null) {
                            item = (PeerPoolItem) peerPoolMap.get(publicKey.toUpperCase());
                            registerNodeInfo.setPublicKey(publicKey.toUpperCase());
                        }
                        initPos = item.initPos;
                        totalPos = item.totalPos;
                        if (item.status == 1 || item.status == 2) {
                            status = 1;
                        } else if (item.status == 3 || item.status == 4) {
                            status = 2;
                        } else if (item.status == 5) {
                            // 黑名单节点为退出状态
                            String authorizeInfo = sdk.getAuthorizeInfo(publicKey, addr);
                            if (StringUtils.hasLength(authorizeInfo)) {
                                JSONObject jsonObject = JSONObject.parseObject(authorizeInfo);
                                initPos = jsonObject.getLong("withdrawUnfreezePos");
                            } else {
                                continue;
                            }
                        }
                    } else {
                        String authorizeInfo = sdk.getAuthorizeInfo(publicKey, addr);
                        if (StringUtils.hasLength(authorizeInfo)) {
                            JSONObject jsonObject = JSONObject.parseObject(authorizeInfo);
                            initPos = jsonObject.getLong("withdrawUnfreezePos");
                        } else {
                            continue;
                        }
                    }
                    registerNodeInfo.setStatus(status);
                    registerNodeInfo.setInitPos(initPos);
                    registerNodeInfo.setTotalPos(totalPos);
                    list.add(registerNodeInfo);
                }
                list.sort((o1, o2) -> {
                    // 先按照status排序(1-在线->3-已退出->2-正在退出)，status相同的情况下按照节点质押数量倒序
                    int compareByStatus = Integer.compare(o1.getStatus(), o2.getStatus());
                    if (compareByStatus != 0) {
                        if (o1.getStatus() == 2 && o2.getStatus() == 3) {
                            return 1;
                        } else if (o1.getStatus() == 3 && o2.getStatus() == 2) {
                            return -1;
                        } else {
                            return compareByStatus;
                        }
                    } else {
                        return Long.compare(o2.getInitPos(), o1.getInitPos());
                    }
                });
            } catch (Exception e) {
                log.error("getAddressRegisterNodeInfo error:{},{}", address, e.getMessage());
            }
        }
        result.setRegisterNodeList(list);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), result);
    }

    public ResponseBean getNodeOnChainConfig(String address, String publicKey) {
        Address addr;
        try {
            addr = Address.decodeBase58(address);
        } catch (Exception e) {
            return new ResponseBean(ErrorInfo.PARAM_ERROR.code(), ErrorInfo.PARAM_ERROR.desc(), null);
        }
        NodeManagementDto nodeManagementDto = new NodeManagementDto();
        NodeInspire nodeInspire = nodeInspireMapper.selectByPrimaryKey(publicKey);
        if (nodeInspire != null) {
            String nodeApr = Optional.ofNullable(nodeInspire.getNodeApy()).orElse("0.00%");
            String userApr = Optional.ofNullable(nodeInspire.getUserApy()).orElse("0.00%");
            nodeManagementDto.setNodeApr(nodeApr);
            nodeManagementDto.setUserApr(userApr);
        }
        try {
            initSDK();
            int currentRound = sdk.getGovernanceView();
            nodeManagementDto.setCurrentRound(currentRound);

            String peerPoolInfoStr = sdk.getPeerPoolInfo(publicKey);
            if (StringUtils.hasLength(peerPoolInfoStr)) {
                JSONObject peerPoolInfo = JSONObject.parseObject(peerPoolInfoStr);
                Long initPos = peerPoolInfo.getLong("initPos");
                Long totalPos = peerPoolInfo.getLong("totalPos");
                long allStake = initPos + totalPos;
                nodeManagementDto.setNodeStake(initPos.toString());
                nodeManagementDto.setUserStake(totalPos.toString());
                nodeManagementDto.setTotalStake(String.valueOf(allStake));
            }

            long promisePos = sdk.getPromisePos(publicKey);
            nodeManagementDto.setPromiseStake(String.valueOf(promisePos));

            String splitFeeStr = sdk.getSplitFee(address);
            if (StringUtils.hasLength(splitFeeStr)) {
                JSONObject splitFee = JSONObject.parseObject(splitFeeStr);
                String reward = splitFee.getBigDecimal("amount").divide(ConstantParam.NINE_BIT_DECIMAL, 9, RoundingMode.DOWN).stripTrailingZeros().toPlainString();
                nodeManagementDto.setReward(reward);
            }

            String attributesStr = sdk.getAttributes(publicKey);
            if (StringUtils.hasLength(attributesStr)) {
                JSONObject attributes = JSONObject.parseObject(attributesStr);
                nodeManagementDto.setCap(attributes.getLong("maxAuthorize").toString());
                nodeManagementDto.setFeeSharingRatioNodeT(attributes.getLong("tPeerCost") + "%");
                nodeManagementDto.setFeeSharingRatioNodeT1(attributes.getLong("t1PeerCost") + "%");
                nodeManagementDto.setFeeSharingRatioNodeT2(attributes.getLong("t2PeerCost") + "%");
                nodeManagementDto.setFeeSharingRatioUserT(attributes.getLong("tStakeCost") + "%");
                nodeManagementDto.setFeeSharingRatioUserT1(attributes.getLong("t1StakeCost") + "%");
                nodeManagementDto.setFeeSharingRatioUserT2(attributes.getLong("t2StakeCost") + "%");
            }

            String authorizeInfoStr = sdk.getAuthorizeInfo(publicKey, addr);
            if (StringUtils.hasLength(authorizeInfoStr)) {
                JSONObject authorizeInfo = JSONObject.parseObject(authorizeInfoStr);
                Long withdrawPos = authorizeInfo.getLong("withdrawPos");
                Long withdrawFreezePos = authorizeInfo.getLong("withdrawFreezePos");
                Long withdrawUnfreezePos = authorizeInfo.getLong("withdrawUnfreezePos");
                long lockedAmount = withdrawPos + withdrawFreezePos;
                nodeManagementDto.setWithdrawableAmount(withdrawUnfreezePos.toString());
                nodeManagementDto.setLockedAmount(String.valueOf(lockedAmount));
            }
        } catch (Exception e) {
            log.error("getNodeOnChainConfig error:{},{},{}", address, publicKey, e.getMessage());
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeManagementDto);
    }

    public ResponseBean getAllStakingAddress() {
        List<String> addressList = governanceMapper.getAllStakingAddress();
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), addressList);
    }

    public ResponseBean getStakingAddressByNode(String publicKey) {
        List<String> addressList = governanceMapper.getStakingAddressByPublicKey(publicKey);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), addressList);
    }

    @Override
    public ResponseBean getMaxNodeDataCycle() {
        int maxCycle = nodeCycleMapper.selectMaxNodeCycle();
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), maxCycle);
    }

    @Override
    public ResponseBean getBadNode(Integer cycle) {
        List<BadNode> nodeList = badNodeMapper.selectBadNodeByCycle(cycle);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeList);
    }

    @Override
    public ResponseBean getBestApr() {
        String apr = nodeInspireMapper.selectBestApr();
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), apr);
    }

    @Override
    public ResponseBean getBestAprAndNode() {
        Map<String, String> result = nodeInspireMapper.selectBestAprAndNode();
        String publicKey = result.get("public_key");
        String appLink = "https://link.onto.app/stake?chain=ont&publicKey=" + publicKey;
        result.put("app_link", appLink);
        result.put("web_link", "https://node.ont.io/app/node-stake");
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), result);
    }


    @Override
    public ResponseBean getAddressRegisterNodeOnt(String address) {
        Address addr;
        try {
            addr = Address.decodeBase58(address);
        } catch (Exception e) {
            return new ResponseBean(ErrorInfo.PARAM_ERROR.code(), ErrorInfo.PARAM_ERROR.desc(), null);
        }
        long registerNodeOnt = 0;
        List<NodeInfoOffChain> registerNodeList = nodeInfoOffChainMapper.selectAllRegisterNodeInfo(address);
        if (!CollectionUtils.isEmpty(registerNodeList)) {
            try {
                initSDK();
                for (NodeInfoOffChain registerNodeInfo : registerNodeList) {
                    String publicKey = registerNodeInfo.getPublicKey();
                    String peerPoolInfoStr = sdk.getPeerPoolInfo(publicKey);
                    if (StringUtils.hasLength(peerPoolInfoStr)) {
                        JSONObject peerPoolInfo = JSONObject.parseObject(peerPoolInfoStr);
                        Long initPos = peerPoolInfo.getLong("initPos");
                        registerNodeOnt += initPos;
                    }
                    String authorizeInfoStr = sdk.getAuthorizeInfo(publicKey, addr);
                    if (StringUtils.hasLength(authorizeInfoStr)) {
                        JSONObject authorizeInfo = JSONObject.parseObject(authorizeInfoStr);
                        Long withdrawPos = authorizeInfo.getLong("withdrawPos");
                        Long withdrawFreezePos = authorizeInfo.getLong("withdrawFreezePos");
                        Long withdrawUnfreezePos = authorizeInfo.getLong("withdrawUnfreezePos");
                        long lockedAmount = withdrawPos + withdrawFreezePos;
                        registerNodeOnt += lockedAmount;
                        registerNodeOnt += withdrawUnfreezePos;
                    }
                }
            } catch (Exception e) {
                log.error("getAddressRegisterNodeOnt error:{},{}", address, e.getMessage());
            }
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), registerNodeOnt);
    }

    @Override
    public ResponseBean getAddressStakingRewards(String address, String publicKey, Integer round) {
        List<StakingRewardsDto> list = governanceMapper.getStakingRewardsByAddress(address, publicKey, round);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), list);
    }

    @Override
    public ResponseBean getAddressStakingSnapshot(String address, String publicKey, Integer round) {
        List<StakingRewardsDto> list = governanceMapper.getStakingSnapshotByAddress(address, publicKey, round);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), list);
    }
}
