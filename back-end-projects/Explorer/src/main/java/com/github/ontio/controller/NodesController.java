package com.github.ontio.controller;

import com.alibaba.fastjson.JSONObject;
import com.github.ontio.aop.RequestLimit;
import com.github.ontio.model.common.PageResponseBean;
import com.github.ontio.model.common.ResponseBean;
import com.github.ontio.model.dao.*;
import com.github.ontio.model.dto.*;
import com.github.ontio.sdk.exception.SDKException;
import com.github.ontio.service.impl.ConfigServiceImpl;
import com.github.ontio.service.impl.NodesServiceImpl;
import com.github.ontio.service.impl.OntSdkServiceImpl;
import com.github.ontio.util.ErrorInfo;
import io.swagger.annotations.ApiOperation;
import lombok.extern.slf4j.Slf4j;
import org.hibernate.validator.constraints.Length;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import javax.validation.constraints.Max;
import javax.validation.constraints.Min;
import javax.validation.constraints.Pattern;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

@Slf4j
@RestController
@Validated
@RequestMapping(value = "/v2/nodes")
public class NodesController {

    private final BigDecimal totalUnStakes = new BigDecimal(655000000);

    private final NodesServiceImpl nodesService;

    private final ConfigServiceImpl configService;

    private final OntSdkServiceImpl ontSdkService;

    @Autowired
    public NodesController(NodesServiceImpl nodesService,
                           ConfigServiceImpl configService,
                           OntSdkServiceImpl ontSdkService) {
        this.nodesService = nodesService;
        this.configService = configService;
        this.ontSdkService = ontSdkService;
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get block count to next round")
    @GetMapping(value = "/block-count-to-next-round")
    public ResponseBean getBlkCountToNxtRnd() {
        NodeOverview nodeOverview = nodesService.getNodeOverviewInfo();
        long maxStakingChangeCount = configService.getMaxStakingChangeCount();
        if (nodeOverview == null || maxStakingChangeCount <= 0) {
            return new ResponseBean(ErrorInfo.INNER_ERROR.code(), ErrorInfo.INNER_ERROR.desc(), "");
        }
        JSONObject result = new JSONObject();
        result.put("count_to_next_round", nodeOverview.getBlkCntToNxtRnd());
        result.put("max_staking_change_count", maxStakingChangeCount);
        result.put("left_time_to_next_round", nodeOverview.getLeftTimeToNextRnd());
        result.put("round_start_time", nodeOverview.getRndStartTime());
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), result);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get block height and time of round history")
    @GetMapping(value = "/round-history")
    public ResponseBean getRndHistory(@RequestParam("page_size") @Max(10) @Min(1) int pageSize,
                                      @RequestParam("page_number") @Min(1) int pageNumber) {
        JSONObject result = nodesService.getRndHistory(pageSize, pageNumber);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), result);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get the number of current staking round")
    @GetMapping(value = "/current-staking-cycle")
    public ResponseBean getCurrentStakingCycle() {
        int currentStakingView = ontSdkService.getGovernanceView();
        if (currentStakingView < 0) {
            return new ResponseBean(ErrorInfo.INNER_ERROR.code(), ErrorInfo.INNER_ERROR.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), currentStakingView);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get total ONT stakes and percentage total ONT stakes of total supply")
    @GetMapping(value = "/current-total-stakes")
    public ResponseBean getCurrentTotalStake() {
        long curtTotalStake = nodesService.getCurrentTotalStake();
        if (curtTotalStake < 0) {
            return new ResponseBean(ErrorInfo.INNER_ERROR.code(), ErrorInfo.INNER_ERROR.desc(), curtTotalStake);
        }
        BigDecimal percent = new BigDecimal(curtTotalStake).multiply(new BigDecimal(100)).divide(totalUnStakes, 4, RoundingMode.HALF_UP);
        JSONObject result = new JSONObject();
        result.put("current_total_stakes", curtTotalStake);
        result.put("current_stakes_percent", percent.toPlainString().concat("%"));
        result.put("total_un_stakes", totalUnStakes.toPlainString());
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), result);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get candidate nodes information")
    @GetMapping(value = "/current-stakes")
    public ResponseBean getCurrentStake(@RequestParam(value = "public_key", required = false) String publicKey) {
        List<NodeInfoOnChainWithRankChange> nodeInfoList = nodesService.getCurrentOnChainStakeInfo(publicKey);
        if (nodeInfoList.size() == 0) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), nodeInfoList);
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeInfoList);
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get single node information")
    @GetMapping(value = "/single-node-info")
    public ResponseBean getSingleNodeInfo(@RequestParam("public_key") @Length(min = 56, max = 128, message = "invalid public key") String publicKey) {
        NodeInfoOnChainDto singleNodeInfo = nodesService.getSingleNodeInfo(publicKey);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), singleNodeInfo);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get nodes register information")
    @GetMapping(value = "/off-chain-infos")
    public ResponseBean getOffChainInfo(@RequestParam(value = "node_type", defaultValue = "-1") Integer nodeType) {
        List<NodeInfoOffChain> nodeInfoList = new ArrayList<>();
        if (nodeType.equals(-1)) {
            nodeInfoList = nodesService.getCurrentOffChainInfo();
        } else if (nodeType.equals(1)) {
            nodeInfoList = nodesService.getCurrentCandidateOffChainInfo();
        } else if (nodeType.equals(2)) {
            nodeInfoList = nodesService.getCurrentConsensusOffChainInfo();
        } else {
            return new ResponseBean(ErrorInfo.PARAM_ERROR.code(), ErrorInfo.PARAM_ERROR.desc(), nodeInfoList);
        }
        if (nodeInfoList.size() == 0) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), nodeInfoList);
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeInfoList);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get candidate and consensus node information by public key")
    @GetMapping(value = "/on-chain-info")
    public ResponseBean getCurrentStakeByPublicKey(@RequestParam("public_key") @Length(min = 56, max = 128, message = "invalid public key") String publicKey) {
        NodeInfoOnChain nodeInfoList = nodesService.getCurrentOnChainInfo(publicKey);
        if (nodeInfoList == null) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeInfoList);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get open node register information by public key")
    @GetMapping(value = "/off-chain-info")
    public ResponseBean getOpenOffChainInfoByPublicKey(@RequestParam("public_key") @Length(min = 56, max = 128, message = "invalid public key") String publicKey) {
        NodeInfoOffChain nodeInfoList = nodesService.getCurrentOffChainInfo(publicKey, null);
        if (nodeInfoList == null) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeInfoList);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get node register information by public key")
    @GetMapping(value = "/off-chain-info/public")
    public ResponseBean getOffChainInfoByPublicKey(@RequestParam("public_key") @Length(min = 56, max = 128, message = "invalid public key") String publicKey,
                                                   @RequestParam(value = "channel", required = false) String channel) {
        NodeInfoOffChain nodeInfoList = nodesService.getCurrentOffChainInfoPublic(publicKey, null, channel);
        if (nodeInfoList == null) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeInfoList);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get reward per 10000 ONT stake unit")
    @GetMapping(value = "/bonus-histories")
    public ResponseBean getBonusHistories() {
        List<NodeBonus> nodeBonusList = nodesService.getNodeBonusHistories();
        if (nodeBonusList.size() != 0) {
            return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeBonusList);
        }
        return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), nodeBonusList);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get latest reward per 10000 ONT stake unit by public key")
    @GetMapping(value = "/latest-bonus")
    public ResponseBean getLatestBonusByAddress(
            @RequestParam(value = "address", defaultValue = "") @Length(min = 34, max = 34, message = "invalid address") String address,
            @RequestParam(value = "public_key", defaultValue = "") @Length(min = 56, max = 128, message = "invalid public key") String publicKey) {
        NodeBonus nodeBonus;
        if (address.length() == 34) {
            nodeBonus = nodesService.getLatestBonusByAddress(address);
        } else if (publicKey.length() != 0) {
            nodeBonus = nodesService.getLatestBonusByPublicKey(publicKey);
        } else {
            return new ResponseBean(ErrorInfo.PARAM_ERROR.code(), ErrorInfo.PARAM_ERROR.desc(), "");
        }
        if (nodeBonus == null) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeBonus);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get candidate and consensus nodes information with bonus")
    @GetMapping(value = "/latest-bonuses-with-infos")
    public ResponseBean getLatestBonusesWithInfos() {
        List<NodeInfoOnChainWithBonus> nodeBonusList = nodesService.getLatestBonusesWithInfos();
        if (nodeBonusList.size() != 0) {
            return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeBonusList);
        }
        return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), nodeBonusList);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get candidate nodes information by name")
    @GetMapping(value = "/latest-bonuses-with-infos/search")
    public ResponseBean searchNodeOnChainWithBonus(@RequestParam("name") @Length(min = 1, max = 100, message = "invalid name") String name) {
        List<NodeInfoOnChainWithBonus> nodeInfoOnChainWithBonus = nodesService.searchNodeOnChainWithBonusByName(name);
        if (nodeInfoOnChainWithBonus.size() == 0) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodeInfoOnChainWithBonus);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get all node in network")
    @GetMapping(value = "/all-in-network")
    public ResponseBean getAllNodes() {
        List<NetNodeInfo> netNodeInfoLst = nodesService.getAllNodes();
        if (netNodeInfoLst.size() == 0) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), netNodeInfoLst);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get active node in network")
    @GetMapping(value = "/active-in-network")
    public ResponseBean getActiveNodes() {
        List<NetNodeInfo> netNodeInfoLst = nodesService.getActiveNetNodes();
        if (netNodeInfoLst.size() == 0) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), netNodeInfoLst);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get the count of sync nodes")
    @GetMapping(value = "/sync-node-count")
    public ResponseBean getSyncNodeCount() {
        long count = nodesService.getSyncNodeCount();
        if (count < 0) {
            return new ResponseBean(ErrorInfo.INNER_ERROR.code(), ErrorInfo.INNER_ERROR.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), count);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get the count of candidate nodes")
    @GetMapping(value = "/candidate-node-count")
    public ResponseBean getCandidateNodeCount() {
        long count = nodesService.getCandidateNodeCount();
        if (count < 0) {
            return new ResponseBean(ErrorInfo.INNER_ERROR.code(), ErrorInfo.INNER_ERROR.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), count);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get the count of consensus nodes")
    @GetMapping(value = "/consensus-node-count")
    public ResponseBean getConsensusNodeCount() {
        long count = nodesService.getConsensusNodeCount();
        if (count < 0) {
            return new ResponseBean(ErrorInfo.INNER_ERROR.code(), ErrorInfo.INNER_ERROR.desc(), "");
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), count);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get the count of nodes")
    @GetMapping(value = "/count")
    public ResponseBean getNodeCount() {
        long syncNodeCount = nodesService.getSyncNodeCount();
        long consensusNodeCount = nodesService.getConsensusNodeCount();
        long candidateNodeCount = nodesService.getCandidateNodeCount();
        if (syncNodeCount < 0 || consensusNodeCount < 0 || candidateNodeCount < 0) {
            return new ResponseBean(ErrorInfo.INNER_ERROR.code(), ErrorInfo.INNER_ERROR.desc(), "");
        }
        long count = syncNodeCount + consensusNodeCount + candidateNodeCount;
        JSONObject result = new JSONObject();
        result.put("sync_node_count", syncNodeCount);
        result.put("consensus_node_count", consensusNodeCount);
        result.put("candidate_node_count", candidateNodeCount);
        result.put("total_node_count", count);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), result);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get the nodes rank change info")
    @GetMapping(value = "/rank-change")
    public ResponseBean getNodeRankChange(@RequestParam(value = "is-desc", defaultValue = "true") Boolean isDesc) {
        List<NodeRankChange> nodePositionChangeList = nodesService.getNodeRankChange(isDesc);
        if (nodePositionChangeList.size() == 0) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), new ArrayList<>());
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodePositionChangeList);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get node rank in history")
    @GetMapping(value = "/ranks/history")
    public ResponseBean getNodeRankHistory() {
        List<NodeRankHistory> nodePositionChangeList = nodesService.getRecentNodeRankHistory();
        if (nodePositionChangeList.size() == 0) {
            return new ResponseBean(ErrorInfo.NOT_FOUND.code(), ErrorInfo.NOT_FOUND.desc(), new ArrayList<>());
        }
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), nodePositionChangeList);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get governance info by peer public key")
    @GetMapping(value = "/governance-info")
    public ResponseBean getGovernanceInfo(
            @RequestParam(value = "pk") @Pattern(regexp = "^[0-9a-f]{60,140}$", message = "Invalid public key") String publicKey,
            @RequestParam(value = "page_number") @Min(value = 1, message = "Invalid page number") Integer pageNum,
            @RequestParam(value = "page_size") @Min(value = 1, message = "Invalid page size") @Max(value = 50, message =
                    "Invalid page size") Integer pageSize
    ) {
        PageResponseBean response = nodesService.getGovernanceInfo(publicKey, pageNum, pageSize);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get nodes inspire")
    @GetMapping(value = "/inspire/all")
    public ResponseBean getNodesInspire(
            @RequestParam(value = "page_number", defaultValue = "1") @Min(value = 1, message = "Invalid page number") Integer pageNum,
            @RequestParam(value = "page_size", defaultValue = "20") @Min(value = 1, message = "Invalid page size") @Max(value = 500, message =
                    "Invalid page size") Integer pageSize
    ) {
        PageResponseBean response = nodesService.getNodesInspire(pageNum, pageSize);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "Get node inspire by public key")
    @GetMapping(value = "/inspire")
    public ResponseBean getNodesInspireByPublicKey(
            @RequestParam(value = "public_key") @Pattern(regexp = "^[0-9a-f]{60,140}$", message = "Invalid public key") String publicKey
    ) {
        NodeInspire response = nodesService.getNodesInspireByPublicKey(publicKey);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "get calculation node inspire info")
    @GetMapping(value = "/node-incentives/calculation-info")
    public ResponseBean getCalculationNodeIncentivesInfo() {
        CalculationInspireInfoDto response = nodesService.getCalculationNodeIncentivesInfo();
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "calculate node inspire")
    @PostMapping(value = "/node-incentives/calculation")
    public ResponseBean calculationNodeIncentives(@RequestBody NodeInspireCalculationDto dto) {
        InspireResultDto response = nodesService.calculationNodeIncentives(dto);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "calculate node inspire")
    @PostMapping(value = "/node-incentives/calculation/v2")
    public ResponseBean calculationNodeIncentivesV2(@RequestBody NodeInspireCalculationDto dto) {
        InspireResultDto response = nodesService.calculationNodeIncentivesV2(dto);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "calculate user inspire")
    @PostMapping(value = "/user-incentives/calculation")
    public ResponseBean calculationUserIncentives(@RequestBody UserInspireCalculationDto dto) throws SDKException {
        InspireResultDto response = nodesService.calculationUserIncentives(dto);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "get all node cycle history")
    @GetMapping(value = "/node-cycle-data/all")
    public ResponseBean getNodeCycleHistoryData(@RequestParam(value = "page_number") @Min(value = 1, message = "Invalid page number") Integer pageNum,
                                                @RequestParam(value = "page_size") @Min(value = 1, message = "Invalid page size") @Max(value = 50, message = "Invalid page size") Integer pageSize) {
        PageResponseBean response = nodesService.getNodeCycleData(pageNum, pageSize);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "get all node cycle history by Node Public key")
    @GetMapping(value = "/node-cycle-data")
    public ResponseBean getNodeCycleHistoryDataByPubKey(@RequestParam("public_key") @Length(min = 56, max = 128, message = "invalid public key") String publicKey,
                                                        @RequestParam(value = "page_number") @Min(value = 1, message = "Invalid page number") Integer pageNum,
                                                        @RequestParam(value = "page_size") @Min(value = 1, message = "Invalid page size") @Max(value = 50, message = "Invalid page size") Integer pageSize) {
        PageResponseBean response = nodesService.getNodeCycleByPubKey(publicKey, pageNum, pageSize);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 30)
    @ApiOperation(value = "query nodes by filter")
    @PostMapping(value = "/get-nodes")
    public ResponseBean getNodes(@RequestBody NodesInfoDto dto) {
        PageResponseBean response = nodesService.getNodesByFilter(dto);
        return new ResponseBean(ErrorInfo.SUCCESS.code(), ErrorInfo.SUCCESS.desc(), response);
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get address register node info")
    @GetMapping(value = "/register-node-list")
    public ResponseBean getAddressRegisterNodeList(@RequestParam @Length(min = 34, max = 34, message = "Incorrect address format") String address) {
        return nodesService.getAddressRegisterNodeList(address);
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get node on chain config")
    @GetMapping(value = "/node-on-chain-config")
    public ResponseBean getNodeOnChainConfig(@RequestParam @Length(min = 34, max = 34, message = "Incorrect address format") String address,
                                             @RequestParam("public_key") @Length(min = 56, max = 128, message = "invalid public key") String publicKey) {
        return nodesService.getNodeOnChainConfig(address, publicKey);
    }

    @RequestLimit(count = 10)
    @ApiOperation(value = "get all staking address")
    @GetMapping(value = "/all-staking-address")
    public ResponseBean getAllStakingAddress() {
        return nodesService.getAllStakingAddress();
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get staking address by node")
    @GetMapping(value = "/staking-address")
    public ResponseBean getStakingAddressByNode(@RequestParam("public_key") @Length(min = 56, max = 128, message = "invalid public key") String publicKey) {
        return nodesService.getStakingAddressByNode(publicKey);
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get max node date cycle")
    @GetMapping(value = "/node-data-cycle")
    public ResponseBean getMaxNodeDataCycle() {
        return nodesService.getMaxNodeDataCycle();
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get bad nodes")
    @GetMapping(value = "/bad-node")
    public ResponseBean getBadNode(@RequestParam Integer cycle) {
        return nodesService.getBadNode(cycle);
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get best apr")
    @GetMapping(value = "/best-apr")
    public ResponseBean getBestApr() {
        return nodesService.getBestApr();
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get best apr")
    @GetMapping(value = "/best-apr-node")
    public ResponseBean getBestAprNode() {
        return nodesService.getBestAprAndNode();
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get address register node ONT")
    @GetMapping(value = "/register-node-ont")
    public ResponseBean getAddressRegisterNodeOnt(@RequestParam @Length(min = 34, max = 34, message = "Incorrect address format") String address) {
        return nodesService.getAddressRegisterNodeOnt(address);
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get address staking rewards")
    @GetMapping(value = "/staking-rewards")
    public ResponseBean getAddressStakingRewards(@RequestParam @Length(min = 34, max = 34, message = "Incorrect address format") String address,
                                                 @RequestParam(value = "public_key", required = false) String publicKey,
                                                 @RequestParam(required = false) Integer round) {
        return nodesService.getAddressStakingRewards(address, publicKey, round);
    }

    @RequestLimit(count = 60)
    @ApiOperation(value = "get address staking snapshot")
    @GetMapping(value = "/staking-snapshot")
    public ResponseBean getAddressStakingSnapshot(@RequestParam @Length(min = 34, max = 34, message = "Incorrect address format") String address,
                                                  @RequestParam(value = "public_key", required = false) String publicKey,
                                                  @RequestParam(required = false) Integer round) {
        return nodesService.getAddressStakingSnapshot(address, publicKey, round);
    }
}
